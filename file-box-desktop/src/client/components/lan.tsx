"use client";

import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import type { PeerState, SharedFile } from "../../shared/types";

const MAX_UPLOAD_BYTES = 100_000_000;

function formatSize(bytes: number) {
  if (bytes < 1000) return `${bytes} B`;
  if (bytes < 1_000_000) return `${(bytes / 1000).toFixed(1)} KB`;
  return `${(bytes / 1_000_000).toFixed(1)} MB`;
}

async function checkResponse(response: Response) {
  if (!response.ok) {
    const data = await response.json().catch(() => null);
    throw new Error(data?.error || `请求失败（${response.status}）`);
  }
  return response;
}

export default function LanScreen() {
  const [node, setNode] = useState<PeerState | null>(null);
  const [host, setHost] = useState("");
  const [port, setPort] = useState("");
  const [connecting, setConnecting] = useState(false);
  const [eventsConnected, setEventsConnected] = useState(false);
  const [files, setFiles] = useState<SharedFile[]>([]);
  const [selected, setSelected] = useState<File[]>([]);
  const [loading, setLoading] = useState(true);
  const [uploading, setUploading] = useState(false);
  const [deleting, setDeleting] = useState<string | null>(null);
  const [error, setError] = useState("");
  const [progress, setProgress] = useState<{ name: string; value: number } | null>(null);
  const [results, setResults] = useState<string[]>([]);
  const inputRef = useRef<HTMLInputElement>(null);
  const refreshing = useRef(false);
  const latestState = useRef<{ name: string; revision: number } | null>(null);
  const uploadRef = useRef<XMLHttpRequest | null>(null);

  const applyState = useCallback((data: PeerState) => {
    const latest = latestState.current;
    if (latest?.name === data.name && latest.revision > data.revision) return;
    latestState.current = { name: data.name, revision: data.revision };
    setFiles(data.files);
    setNode(data);
  }, []);

  const refresh = useCallback(async () => {
    if (refreshing.current) return;
    refreshing.current = true;
    try {
      const response = await checkResponse(await fetch("/api/files", { cache: "no-store" }));
      const data: PeerState = await response.json();
      applyState(data);
      setError("");
    } catch (error) {
      setError(error instanceof Error ? error.message : "无法读取文件列表，请检查网络后重试");
    } finally {
      refreshing.current = false;
      setLoading(false);
    }
  }, [applyState]);

  useEffect(() => {
    const initialLoad = setTimeout(() => void refresh(), 0);
    const events = new EventSource("/api/events");
    events.onopen = () => setEventsConnected(true);
    events.onmessage = (event) => {
      const data: PeerState = JSON.parse(event.data);
      applyState(data);
      setLoading(false);
      setError("");
    };
    events.onerror = () => setEventsConnected(false);
    const onVisible = () => {
      if (document.visibilityState === "visible") void refresh();
    };
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      clearTimeout(initialLoad);
      events.close();
      document.removeEventListener("visibilitychange", onVisible);
      uploadRef.current?.abort();
    };
  }, [refresh, applyState]);

  function upload(file: File) {
    return new Promise<void>((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      uploadRef.current = xhr;
      xhr.open("POST", `/api/files?name=${encodeURIComponent(file.name)}`);
      xhr.setRequestHeader("Content-Type", file.type || "application/octet-stream");
      xhr.setRequestHeader("X-File-Size", String(file.size));
      xhr.timeout = 10 * 60 * 1000;
      xhr.upload.onprogress = (event) => {
        if (event.lengthComputable) setProgress({ name: file.name, value: Math.round(event.loaded / event.total * 100) });
      };
      xhr.onload = () => {
        if (xhr.status >= 200 && xhr.status < 300) resolve();
        else {
          let message = `上传失败（${xhr.status}）`;
          try { message = JSON.parse(xhr.responseText).error || message; } catch { /* Non-JSON server error. */ }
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
    if (uploading || selected.length === 0) return;
    setUploading(true);
    setResults([]);
    try {
      for (const file of selected) {
        setProgress({ name: file.name, value: 0 });
        try {
          if (file.size > MAX_UPLOAD_BYTES) throw new Error("单个文件不能超过 100 MB");
          await upload(file);
          setResults((items) => [...items, `${file.name}：已在本机共享`]);
        } catch (error) {
          setResults((items) => [...items, `${file.name}：${error instanceof Error ? error.message : "上传失败"}`]);
        }
      }
    } finally {
      uploadRef.current = null;
      setUploading(false);
      setProgress(null);
      setSelected([]);
      if (inputRef.current) inputRef.current.value = "";
      await refresh();
    }
  }

  async function remove(file: SharedFile) {
    if (!window.confirm(`确定移除本机共享文件“${file.name}”吗？原始文件不受影响。`)) return;
    setDeleting(file.id);
    try {
      await checkResponse(await fetch(`/api/files/${file.id}`, { method: "DELETE" }));
      await refresh();
    } catch (error) {
      window.alert(error instanceof Error ? error.message : "删除失败，请重试");
    } finally {
      setDeleting(null);
    }
  }

  async function connect(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setConnecting(true);
    try {
      await checkResponse(await fetch("/api/peers", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ host: host.trim(), port: Number(port) }) }));
      await refresh();
    } catch (error) {
      window.alert(error instanceof Error ? error.message : "连接失败");
    } finally {
      setConnecting(false);
    }
  }

  return (
    <section aria-label="局域网文件">
      <h2>局域网文件</h2>
      <p>电脑与 Android 连接同一 Wi-Fi，并保持手机应用打开。本机适配器会自动发现设备，直接同步共享目录和传输文件。</p>
      <p role="status">{node ? `已连接 ${node.peers.filter((peer) => peer.online).length} 台设备 · 本机协议端口 ${node.port}` : "正在连接本机适配器…"} · {eventsConnected ? "目录实时同步中" : "目录连接中断，正在重连…"}</p>
      {node?.warning && <p role="alert">{node.warning}</p>}
      <details>
        <summary>设备连接</summary>
        <p>本机节点：{node?.name ?? "…"}。手机文件保留在手机，下载时从该手机直接读取；设备离线后会移除其文件列表。</p>
        <p>电脑防火墙需要允许局域网入站 UDP 5353（发现设备）和 TCP {node?.port ?? 38457}（目录与文件传输）。只放行网页端口 3000 无法完成设备互通。</p>
        <ul>{node?.peers.map((peer) => <li key={peer.name}>{peer.name}（{peer.host}:{peer.port}）：{peer.online ? "已连接" : "正在重试"}</li>)}</ul>
        <form onSubmit={connect}>
          <p>自动发现受阻时，可填写已知的设备 TCP 协议地址。这里不是云端服务地址。</p>
          <label htmlFor="host">局域网 IPv4：</label><input id="host" value={host} onChange={(event) => setHost(event.target.value)} placeholder="192.168.1.10" required />
          <label htmlFor="port">TCP 端口：</label><input id="port" type="number" min={1} max={65535} value={port} onChange={(event) => setPort(event.target.value)} required />
          <button type="submit" disabled={connecting}>{connecting ? "正在添加…" : "连接设备"}</button>
        </form>
      </details>
      <section aria-labelledby="upload-title">
        <h2 id="upload-title">共享本机文件</h2>
        <p>选择文件后保存一份到本机共享目录，手机会自动看到并可直接下载。支持多选、同名文件，单个文件最大 100 MB。</p>
        <form onSubmit={onUpload}>
          <label htmlFor="files">选择文件：</label>
          <input ref={inputRef} id="files" type="file" multiple disabled={uploading} onChange={(event) => setSelected(Array.from(event.target.files ?? []))} />
          <button type="submit" disabled={uploading || selected.length === 0}>{uploading ? "正在添加…" : "添加到共享"}</button>
        </form>
        {selected.length > 0 && <p>已选择 {selected.length} 个文件，共 {formatSize(selected.reduce((total, file) => total + file.size, 0))}</p>}
        {progress && <p role="status">{progress.name}：<progress aria-label="上传进度" value={progress.value} max={100} /> {progress.value}%{progress.value === 100 ? "，正在保存…" : ""}</p>}
        {results.length > 0 && <ul aria-live="polite">{results.map((result, index) => <li key={index}>{result}</li>)}</ul>}
      </section>
      <section aria-labelledby="list-title">
        <h2 id="list-title">共享文件（{files.length}）</h2>
        <p>设备目录变更会自动同步。<button type="button" onClick={() => void refresh()}>刷新列表</button></p>
        {error && <p role="alert">{error}</p>}
        {loading ? <p role="status">正在读取文件…</p> : files.length === 0 ? <p>还没有文件，请先上传。</p> : (
          <table>
            <caption>所有设备共享的文件</caption>
            <thead><tr><th scope="col">文件名</th><th scope="col">大小</th><th scope="col">来源设备</th><th scope="col">操作</th></tr></thead>
            <tbody>{files.map((file) => (
              <tr key={`${file.peer ?? "local"}/${file.id}`}>
                <td>{file.name}</td>
                <td>{formatSize(file.size)}</td>
                <td>{file.source}</td>
                <td><a href={`/api/files/${file.id}${file.peer ? `?peer=${encodeURIComponent(file.peer)}` : ""}`} download={file.name}>下载</a>{" "}{file.peer === null && <button type="button" disabled={deleting !== null} onClick={() => void remove(file)}>{deleting === file.id ? "移除中…" : "移除共享"}</button>}</td>
              </tr>
            ))}</tbody>
          </table>
        )}
      </section>
    </section>
  );
}
