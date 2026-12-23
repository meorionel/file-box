"use client";
/* eslint-disable @next/next/no-img-element -- Private previews use browser blob URLs. */

import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import type { RemoteFile, RemoteState } from "@/lib/types";

type Preview = { file: RemoteFile; kind: "image" | "video" | "audio" | "pdf" | "text"; url?: string; text?: string };

async function request(path: string, options?: RequestInit) {
  const response = await fetch(path, { ...options, cache: "no-store" });
  if (!response.ok) {
    const data = await response.json().catch(() => null);
    throw new Error(data?.error || `请求失败（${response.status}）`);
  }
  return response;
}

function size(bytes: number) {
  if (bytes < 1000) return `${bytes} B`;
  if (bytes < 1_000_000) return `${(bytes / 1000).toFixed(1)} KB`;
  return `${(bytes / 1_000_000).toFixed(1)} MB`;
}

export default function RemoteScreen({ active }: { active: boolean }) {
  const [state, setState] = useState<RemoteState | null>(null);
  const [address, setAddress] = useState("");
  const [token, setToken] = useState("");
  const [error, setError] = useState("");
  const [working, setWorking] = useState(false);
  const [selected, setSelected] = useState<File[]>([]);
  const [progress, setProgress] = useState<{ name: string; percent: number } | null>(null);
  const [results, setResults] = useState<string[]>([]);
  const [eventsConnected, setEventsConnected] = useState(false);
  const [preview, setPreview] = useState<Preview | null>(null);
  const previewURL = useRef<string | null>(null);
  const previewRequest = useRef<AbortController | null>(null);
  const fileInput = useRef<HTMLInputElement>(null);
  const uploadRef = useRef<XMLHttpRequest | null>(null);
  const latest = useRef<{ session: string; revision: number } | null>(null);
  const addressEdited = useRef(false);

  const apply = useCallback((data: RemoteState) => {
    if (latest.current?.session === data.session && latest.current.revision > data.revision) return;
    latest.current = { session: data.session, revision: data.revision };
    setState(data);
    if (!addressEdited.current) setAddress(data.url);
  }, []);

  useEffect(() => {
    let disposed = false;
    void request("/api/remote/state").then((response) => response.json()).then((data: RemoteState) => {
      if (!disposed) apply(data);
    }).catch(() => { if (!disposed) setError("无法读取远程连接设置，请检查本机适配器"); });
    return () => {
      disposed = true; uploadRef.current?.abort(); previewRequest.current?.abort();
      if (previewURL.current) URL.revokeObjectURL(previewURL.current);
    };
  }, [apply]);

  useEffect(() => {
    if (!active) return;
    let events: EventSource | null = null;
    const update = () => {
      if (document.visibilityState !== "visible") { events?.close(); events = null; setEventsConnected(false); return; }
      if (events) return;
      events = new EventSource("/api/remote/events");
      events.onopen = () => setEventsConnected(true);
      events.onerror = () => setEventsConnected(false);
      events.onmessage = (event) => { apply(JSON.parse(event.data)); setError(""); };
    };
    const start = setTimeout(update, 0);
    document.addEventListener("visibilitychange", update);
    return () => { clearTimeout(start); events?.close(); document.removeEventListener("visibilitychange", update); };
  }, [active, apply]);

  async function connect(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setWorking(true); setError("");
    try {
      const response = await request("/api/remote/connect", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ url: address.trim(), token }) });
      apply(await response.json()); setToken(""); closePreview();
    } catch (error) { setError(error instanceof Error ? error.message : "连接失败"); }
    finally { setWorking(false); }
  }

  async function refresh() {
    setWorking(true); setError("");
    try { apply(await (await request("/api/remote/refresh", { method: "POST" })).json()); }
    catch (error) { setError(error instanceof Error ? error.message : "刷新失败"); }
    finally { setWorking(false); }
  }

  function upload(file: File) {
    return new Promise<void>((resolve, reject) => {
      const xhr = new XMLHttpRequest(); uploadRef.current = xhr;
      xhr.open("POST", `/api/remote/files?name=${encodeURIComponent(file.name)}`);
      xhr.setRequestHeader("Content-Type", file.type || "application/octet-stream");
      xhr.setRequestHeader("X-File-Size", String(file.size)); xhr.timeout = 10 * 60 * 1000;
      xhr.upload.onprogress = (event) => {
        if (event.lengthComputable) setProgress({ name: file.name, percent: Math.round(event.loaded / event.total * 100) });
      };
      xhr.onload = () => {
        if (xhr.status >= 200 && xhr.status < 300) resolve();
        else {
          let message = `上传失败（${xhr.status}）`;
          try { message = JSON.parse(xhr.responseText).error || message; } catch { /* Non-JSON response. */ }
          reject(new Error(message));
        }
      };
      xhr.onerror = () => reject(new Error("网络连接中断，请重试"));
      xhr.ontimeout = () => reject(new Error("上传超时，请重试"));
      xhr.onabort = () => reject(new Error("上传已取消"));
      xhr.send(file);
    });
  }

  async function onUpload(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (working || selected.length === 0 || !state?.connected) return;
    setWorking(true); setResults([]); setError("");
    try {
      for (const file of selected) {
        setProgress({ name: file.name, percent: 0 });
        try {
          if (file.size > state.maxUploadBytes) throw new Error(`文件不能超过 ${size(state.maxUploadBytes)}`);
          await upload(file); setResults((items) => [...items, `${file.name}：已上传到远程`]);
        } catch (error) { setResults((items) => [...items, `${file.name}：${error instanceof Error ? error.message : "上传失败"}`]); }
      }
    } finally {
      uploadRef.current = null; setWorking(false); setProgress(null); setSelected([]);
      if (fileInput.current) fileInput.current.value = "";
    }
  }

  async function remove(file: RemoteFile) {
    if (!window.confirm(`确定永久删除远程文件“${file.name}”吗？所有在线设备都会同步此更改。`)) return;
    setWorking(true); setError("");
    try {
      await request(`/api/remote/files/${file.id}`, { method: "DELETE" });
      apply(await (await request("/api/remote/state")).json());
    } catch (error) { setError(error instanceof Error ? error.message : "删除失败"); }
    finally { setWorking(false); }
  }

  function closePreview() {
    previewRequest.current?.abort();
    if (previewURL.current) URL.revokeObjectURL(previewURL.current);
    previewURL.current = null; setPreview(null);
  }

  async function openPreview(file: RemoteFile) {
    const mime = file.mime.split(";")[0].toLowerCase();
    const kind: Preview["kind"] | null = /^image\/(png|jpeg|gif|webp|avif|bmp)$/.test(mime) ? "image"
      : mime.startsWith("video/") ? "video" : mime.startsWith("audio/") ? "audio"
      : mime === "application/pdf" ? "pdf" : mime.startsWith("text/") || ["application/json", "application/xml"].includes(mime) ? "text" : null;
    if (!kind) { setError("此格式请下载后使用本机应用打开"); return; }
    if (kind === "text" && file.size > 2 * 1024 * 1024) { setError("文本预览最多支持 2 MB，请下载后打开"); return; }
    closePreview(); setWorking(true); setError("");
    const controller = new AbortController(); previewRequest.current = controller;
    try {
      const blob = await (await request(`/api/remote/files/${file.id}`, { signal: controller.signal })).blob();
      if (controller.signal.aborted) return;
      if (kind === "text") {
        const text = await blob.text();
        if (!controller.signal.aborted) setPreview({ file, kind, text });
      }
      else {
        const url = URL.createObjectURL(new Blob([blob], { type: mime }));
        previewURL.current = url; setPreview({ file, kind, url });
      }
    } catch (error) { if (!controller.signal.aborted) setError(error instanceof Error ? error.message : "预览失败，请下载后打开"); }
    finally { setWorking(false); }
  }

  const busy = working || !!state?.busy;
  return (
    <section aria-label="远程文件">
      <h2>远程文件</h2>
      <form onSubmit={connect}>
        <fieldset disabled={busy}>
          <legend>服务端连接</legend>
          <p><label htmlFor="server-url">服务端地址：</label><input id="server-url" type="url" required value={address} placeholder="https://file-box.example.workers.dev" onChange={(event) => { addressEdited.current = true; setAddress(event.target.value); }} /></p>
          <p><label htmlFor="server-token">访问令牌：</label><input id="server-token" type="password" autoComplete="off" value={token} placeholder={state?.hasToken ? "已保存；留空继续使用" : "API_TOKEN"} onChange={(event) => setToken(event.target.value)} /></p>
          <button type="submit">连接并保存</button>
        </fieldset>
      </form>
      <p role="status">{state?.connected ? state.realtimeConnected && eventsConnected ? "实时同步中" : "已连接，实时同步正在重连，可手动刷新" : busy ? "正在连接…" : "尚未连接服务端"}</p>
      {state?.connected && <p>当前服务端：{state.url} · 单个文件最大 {size(state.maxUploadBytes)}</p>}
      {state?.message && <p role="status">{state.message}</p>}
      {error && <p role="alert">{error}</p>}
      <h3>上传到远程</h3>
      <form onSubmit={onUpload}>
        <label htmlFor="remote-files">选择文件：</label>
        <input id="remote-files" ref={fileInput} type="file" multiple disabled={busy || !state?.connected} onChange={(event) => setSelected(Array.from(event.target.files ?? []))} />
        <button type="submit" disabled={busy || !state?.connected || selected.length === 0}>上传到远程</button>
      </form>
      {progress && <p role="status">{progress.name}：<progress aria-label="远程上传进度" value={progress.percent} max={100} /> {progress.percent}%{progress.percent === 100 ? "，正在传送并保存到远程…" : ""}</p>}
      {results.length > 0 && <ul aria-live="polite">{results.map((result, index) => <li key={index}>{result}</li>)}</ul>}
      <h3>远程列表（{state?.files.length ?? 0}）</h3>
      <button type="button" disabled={busy || !state?.connected} onClick={() => void refresh()}>刷新远程列表</button>
      {state?.connected && state.files.length === 0 && <p>暂无远程文件，请先上传。</p>}
      {!!state?.files.length && <table>
        <caption>远程服务共享的文件</caption>
        <thead><tr><th scope="col">文件名</th><th scope="col">大小</th><th scope="col">上传时间</th><th scope="col">操作</th></tr></thead>
        <tbody>{state.files.map((file) => <tr key={file.id}>
          <td>{file.name}</td><td>{size(file.size)}</td><td><time dateTime={file.uploadedAt}>{new Date(file.uploadedAt).toLocaleString("zh-CN")}</time></td>
          <td><button type="button" disabled={busy} onClick={() => void openPreview(file)}>预览</button>{" "}<a href={`/api/remote/files/${file.id}`} download={file.name}>下载</a>{" "}<button type="button" disabled={busy} onClick={() => void remove(file)}>删除</button></td>
        </tr>)}</tbody>
      </table>}
      {preview && <section aria-label="文件预览">
        <h3>{preview.file.name}</h3><button type="button" onClick={closePreview}>关闭预览</button>
        {preview.kind === "image" && <img src={preview.url} alt={preview.file.name} />}
        {preview.kind === "video" && <video src={preview.url} controls />}
        {preview.kind === "audio" && <audio src={preview.url} controls />}
        {preview.kind === "pdf" && <object data={preview.url} type="application/pdf"><p>浏览器无法显示此 PDF，请下载后打开。</p></object>}
        {preview.kind === "text" && <pre>{preview.text}</pre>}
      </section>}
    </section>
  );
}
