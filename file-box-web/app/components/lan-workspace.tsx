"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { Icon } from "@iconify/react";
import fileIcon from "@iconify-icons/tabler/file";
import photoIcon from "@iconify-icons/tabler/photo";
import filePdfIcon from "@iconify-icons/tabler/file-type-pdf";
import fileTextIcon from "@iconify-icons/tabler/file-text";
import type { PeerState, SharedFile } from "@/lib/types";
import MonacoText from "./monaco-text";

export type WorkspaceFile = SharedFile & { downloadUrl?: string };

export function fileKey(file: SharedFile) {
  return JSON.stringify([file.peer, file.id]);
}

export function fileUrl(file: WorkspaceFile) {
  return file.downloadUrl ?? `/api/files/${encodeURIComponent(file.id)}${file.peer ? `?peer=${encodeURIComponent(file.peer)}` : ""}`;
}

export function formatSize(bytes: number) {
  if (bytes < 1000) return `${bytes} B`;
  if (bytes < 1_000_000) return `${(bytes / 1000).toFixed(1)} KB`;
  if (bytes < 1_000_000_000) return `${(bytes / 1_000_000).toFixed(1)} MB`;
  return `${(bytes / 1_000_000_000).toFixed(1)} GB`;
}

export function previewKind(file: SharedFile) {
  if (/^image\/(png|jpeg|gif|webp|avif|bmp|svg\+xml)$/i.test(file.mime) || /\.(png|jpe?g|gif|webp|avif|bmp|svg)$/i.test(file.name)) return "image";
  if (file.mime === "application/pdf" || /\.pdf$/i.test(file.name)) return "pdf";
  if (file.mime.startsWith("text/") || ["application/json", "application/xml"].includes(file.mime.split(";")[0]) || /\.(txt|md|csv|json|log|xml|ya?ml|toml|ini|js|jsx|ts|tsx|css|html|py|java|sh|sql|kt|go|rs|c|h|cpp)$/i.test(file.name)) return "text";
  return "other";
}

export function FileTypeIcon({ file }: { file: SharedFile }) {
  const kind = previewKind(file);
  const icon = kind === "image" ? photoIcon : kind === "pdf" ? filePdfIcon : kind === "text" ? fileTextIcon : fileIcon;
  return <Icon icon={icon} width={22} height={22} aria-hidden="true" />;
}

export function useLanWorkspace(enabled: boolean) {
  const [node, setNode] = useState<PeerState | null>(null);
  const [selectedKey, setSelectedKey] = useState<string | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(true);
  const [connected, setConnected] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const latest = useRef<PeerState | null>(null);

  const apply = useCallback((data: PeerState) => {
    if (latest.current?.name === data.name && latest.current.revision > data.revision) return;
    latest.current = data;
    setNode(data);
    setError("");
    setLoading(false);
  }, []);

  useEffect(() => {
    if (!enabled) return;
    const controller = new AbortController();
    async function refresh() {
      try {
        const response = await fetch("/api/files", { cache: "no-store", signal: controller.signal });
        if (!response.ok) throw new Error("无法读取局域网文件，请检查本机服务是否运行。");
        apply(await response.json());
      } catch (err) {
        if (controller.signal.aborted) return;
        setError(err instanceof Error ? err.message : "无法读取文件列表");
        setLoading(false);
      }
    }
    void refresh();
    const events = new EventSource("/api/events");
    events.onopen = () => setConnected(true);
    events.onmessage = (event) => {
      try { apply(JSON.parse(event.data)); } catch { setError("文件列表同步失败，请刷新重试。"); }
    };
    events.onerror = () => setConnected(false);
    const onVisible = () => { if (document.visibilityState === "visible") void refresh(); };
    document.addEventListener("visibilitychange", onVisible);
    const timer = setInterval(() => void refresh(), 15_000);
    return () => {
      controller.abort();
      events.close();
      clearInterval(timer);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [enabled, apply]);

  const files = node?.files ?? [];
  const selected = files.find((file) => fileKey(file) === selectedKey) ?? null;

  async function remove() {
    if (!selected || selected.peer !== null || deleting) return;
    if (!window.confirm(`移除共享文件“${selected.name}”？原始文件不受影响。`)) return;
    setDeleting(true);
    try {
      const response = await fetch(fileUrl(selected), { method: "DELETE" });
      if (!response.ok) {
        const data = await response.json().catch(() => null);
        throw new Error(data?.error || "删除失败，请重试。");
      }
      // Apply locally so the selection clears even before the next realtime event.
      setNode((current) => current ? { ...current, files: current.files.filter((file) => fileKey(file) !== fileKey(selected)) } : current);
      setSelectedKey(null);
      setError("");
    } catch (err) {
      setError(err instanceof Error ? err.message : "删除失败，请重试。");
    } finally {
      setDeleting(false);
    }
  }

  async function refresh() {
    const response = await fetch("/api/files", { cache: "no-store" });
    if (!response.ok) throw new Error("无法刷新文件列表");
    apply(await response.json());
  }

  return { node, files, selected, setSelectedKey, error, loading, connected, deleting, remove, refresh };
}

type Preview = { status: "loading" } | { status: "ready"; text?: string; url?: string } | { status: "error"; message: string };

function SelectedFilePreview({ file }: { file: WorkspaceFile }) {
  const kind = previewKind(file);
  const limit = kind === "text" ? 2_000_000 : 50_000_000;
  const url = fileUrl(file);
  const size = file.size;
  const extension = file.name.split(".").pop()?.toLowerCase();
  const imageMimes: Record<string, string> = { png: "image/png", jpg: "image/jpeg", jpeg: "image/jpeg", gif: "image/gif", webp: "image/webp", avif: "image/avif", bmp: "image/bmp", svg: "image/svg+xml" };
  const previewMime = kind === "pdf" ? "application/pdf" : imageMimes[extension ?? ""] ?? file.mime;
  const [preview, setPreview] = useState<Preview>({ status: "loading" });

  useEffect(() => {
    if (kind === "other" || size > limit) return;
    const controller = new AbortController();
    let objectUrl: string | undefined;
    async function load() {
      try {
        const response = await fetch(url, { signal: controller.signal });
        if (!response.ok) throw new Error("无法读取文件，设备可能已离线。");
        if (!response.body) throw new Error("文件内容为空。");
        const reader = response.body.getReader();
        const chunks: BlobPart[] = [];
        let received = 0;
        while (true) {
          const { done, value } = await reader.read();
          if (done) break;
          received += value.byteLength;
          if (received > limit) {
            await reader.cancel();
            throw new Error("文件超过预览大小限制，请下载后查看。");
          }
          chunks.push(value);
        }
        if (controller.signal.aborted) return;
        const blob = new Blob(chunks);
        if (kind === "text") {
          const text = await blob.text();
          if (text.includes("\u0000")) throw new Error("此文件不是可预览的文本，请下载后查看。");
          if (!controller.signal.aborted) setPreview({ status: "ready", text });
        } else {
          // The download API uses attachment/octet-stream; create a typed URL for preview only.
          objectUrl = URL.createObjectURL(new Blob([blob], { type: previewMime }));
          setPreview({ status: "ready", url: objectUrl });
        }
      } catch (err) {
        if (!controller.signal.aborted) setPreview({ status: "error", message: err instanceof Error ? err.message : "预览失败" });
      }
    }
    void load();
    return () => {
      controller.abort();
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [url, size, kind, limit, previewMime]);

  if (kind === "other") return <PreviewMessage message="此格式暂不支持预览，可使用右上角的下载按钮。" />;
  if (file.size > limit) return <PreviewMessage message={`文件超过 ${formatSize(limit)} 的预览限制，请下载后查看。`} />;
  if (preview.status === "loading") return <PreviewMessage message="正在加载预览…" />;
  if (preview.status === "error") return <PreviewMessage message={preview.message} />;
  if (kind === "text") return <MonacoText name={file.name} value={preview.text ?? ""} readOnly />;
  if (kind === "pdf") return <iframe className="file-pdf-preview" src={preview.url} title={`${file.name} PDF 预览`} />;
  return (
    <div className="file-image-preview">
      {/* Local blob URLs preserve the original file without server image optimization. */}
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img src={preview.url} alt={file.name} onError={() => setPreview({ status: "error", message: "无法预览此图片，请下载后查看。" })} />
    </div>
  );
}

function PreviewMessage({ message }: { message: string }) {
  return <div className="preview-message" role="status"><Icon icon={fileIcon} width={32} height={32} aria-hidden="true" /><p>{message}</p></div>;
}

export function FilePreview({ file }: { file: WorkspaceFile | null }) {
  if (!file) return <PreviewMessage message="选择左侧文件以预览" />;
  return <SelectedFilePreview key={`${fileUrl(file)}:${fileKey(file)}:${file.size}:${file.mime}`} file={file} />;
}
