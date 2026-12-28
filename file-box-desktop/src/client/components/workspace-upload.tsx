"use client";

import { useEffect, useImperativeHandle, useRef, useState, type ChangeEvent, type Ref } from "react";
import { Icon } from "@iconify/react";
import uploadIcon from "@iconify-icons/tabler/upload";
import xIcon from "@iconify-icons/tabler/x";
import { Button } from "@cloudflare/kumo/components/button";
import { formatSize } from "./lan-workspace";

export type UploadHandle = { uploadFiles: (files: File[]) => Promise<void>; trigger: () => void };

type Progress = { name: string; index: number; total: number; percent: number };
type Result = { name: string; error?: string };

export default function WorkspaceUpload({ remote, disabled, maxBytes, onUploaded, getFile, label = "上传文件", onUploadingChange, ref, icon = uploadIcon, onFileUploaded }: {
  ref?: Ref<UploadHandle>;
  icon?: typeof uploadIcon;
  onFileUploaded?: (id: string) => void;
  remote: boolean;
  disabled: boolean;
  maxBytes: number;
  onUploaded: () => Promise<void>;
  getFile?: () => File;
  label?: string;
  onUploadingChange?: (uploading: boolean) => void;
}) {
  const input = useRef<HTMLInputElement>(null);
  const request = useRef<XMLHttpRequest | null>(null);
  const running = useRef(false);
  const mounted = useRef(true);
  const [progress, setProgress] = useState<Progress | null>(null);
  const [results, setResults] = useState<Result[]>([]);
  const [notice, setNotice] = useState(false);
  const [syncError, setSyncError] = useState("");

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      request.current?.abort();
    };
  }, []);

  function upload(file: File, index: number, total: number) {
    return new Promise<void>((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      request.current = xhr;
      xhr.open("POST", `${remote ? "/api/remote/files" : "/api/files"}?name=${encodeURIComponent(file.name)}`);
      xhr.setRequestHeader("Content-Type", file.type || "application/octet-stream");
      xhr.setRequestHeader("X-File-Size", String(file.size));
      xhr.timeout = 10 * 60 * 1000;
      xhr.upload.onprogress = (event) => {
        if (event.lengthComputable && mounted.current) setProgress({ name: file.name, index, total, percent: Math.round(event.loaded / event.total * 100) });
      };
      xhr.onload = () => {
        if (xhr.status >= 200 && xhr.status < 300) {
          try { const data = JSON.parse(xhr.responseText); if (typeof data.id === "string") onFileUploaded?.(data.id); } catch { /* Upload succeeded without metadata. */ }
          resolve();
        }
        else {
          let message = `上传失败（${xhr.status}）`;
          try { message = JSON.parse(xhr.responseText).error || message; } catch { /* Non-JSON error response. */ }
          reject(new Error(message));
        }
      };
      xhr.onerror = () => reject(new Error("网络连接中断，请重试"));
      xhr.ontimeout = () => reject(new Error("上传超时，请重试"));
      xhr.onabort = () => reject(new Error("上传已取消"));
      xhr.send(file);
    });
  }

  async function uploadFiles(files: File[]) {
    if (disabled || running.current || files.length === 0) return;
    running.current = true;
    onUploadingChange?.(true);
    setResults([]);
    setSyncError("");
    setNotice(true);
    let uploaded = 0;
    try {
      for (const [index, file] of files.entries()) {
        if (!mounted.current) break;
        setProgress({ name: file.name, index: index + 1, total: files.length, percent: 0 });
        let error: string | undefined;
        try {
          if (file.size > maxBytes) throw new Error(`文件不能超过 ${formatSize(maxBytes)}`);
          await upload(file, index + 1, files.length);
          uploaded++;
        } catch (err) { error = err instanceof Error ? err.message : "上传失败"; }
        if (mounted.current) setResults((current) => [...current, { name: file.name, error }]);
      }
      if (uploaded > 0 && mounted.current) {
        try { await onUploaded(); }
        catch { if (mounted.current) setSyncError("文件已上传，列表暂未刷新，请稍后重试。"); }
      }
    } finally {
      request.current = null;
      running.current = false;
      onUploadingChange?.(false);
      if (mounted.current) setProgress(null);
    }
  }

  function selectFiles(event: ChangeEvent<HTMLInputElement>) {
    const files = Array.from(event.target.files ?? []);
    event.target.value = "";
    void uploadFiles(files);
  }

  function trigger() {
    if (!getFile) { input.current?.click(); return; }
    try { void uploadFiles([getFile()]); }
    catch (err) {
      setResults([{ name: "编辑内容", error: err instanceof Error ? err.message : "无法上传编辑内容" }]);
      setSyncError("");
      setNotice(true);
    }
  }

  useImperativeHandle(ref, () => ({ uploadFiles, trigger }));

  const title = disabled ? remote ? "请先连接远程服务" : "正在连接局域网服务" : remote ? "上传到远程" : "上传到局域网";
  return (
    <>
      {!getFile && <input ref={input} type="file" multiple hidden aria-label="选择上传文件" disabled={disabled || !!progress} onChange={selectFiles} />}
      <Button variant="ghost" shape="square" aria-label={label} title={disabled ? title : label} disabled={disabled || !!progress} aria-busy={!!progress} onClick={trigger}>
        <Icon icon={icon} width={20} height={20} aria-hidden="true" />
      </Button>
      {notice && <section className="upload-notice" aria-label="上传状态">
        <div className="upload-notice-heading"><span>{progress ? `正在上传 ${progress.index}/${progress.total}` : `已上传 ${results.filter((result) => !result.error).length} 个文件`}</span>
          {!progress && <Button variant="ghost" shape="square" aria-label="关闭上传状态" onClick={() => setNotice(false)}><Icon icon={xIcon} width={16} height={16} aria-hidden="true" /></Button>}
        </div>
        <div role="status" aria-live="polite">
          {progress && <><p className="upload-file-name" title={progress.name}>{progress.name}</p><progress value={progress.percent} max={100} aria-label="上传进度" /><p>{progress.percent === 100 ? "正在保存文件…" : `${progress.percent}%`}</p></>}
          {!progress && <p>{results.some((result) => result.error) ? "部分文件上传失败" : remote ? "文件已上传到远程" : "文件已在局域网共享"}</p>}
        </div>
        {results.some((result) => result.error) && <ul className="upload-errors" role="alert">{results.filter((result) => result.error).map((result, index) => <li key={index}>{result.name}：{result.error}</li>)}</ul>}
        {syncError && <p className="workspace-error" role="alert">{syncError}</p>}
      </section>}
    </>
  );
}
