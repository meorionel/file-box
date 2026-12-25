"use client";

import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { Button } from "@cloudflare/kumo/components/button";
import type { RemoteState } from "../../shared/types";
import { fileKey, fileUrl, type WorkspaceFile } from "./lan-workspace";

async function request(url: string, options?: RequestInit) {
  const response = await fetch(url, { ...options, cache: "no-store" });
  if (!response.ok) {
    const data = await response.json().catch(() => null);
    throw new Error(data?.error || `请求失败（${response.status}）`);
  }
  return response;
}

export function useRemoteWorkspace(enabled: boolean) {
  const [state, setState] = useState<RemoteState | null>(null);
  const [selectedKey, setSelectedKey] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [working, setWorking] = useState(false);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const latest = useRef<RemoteState | null>(null);

  const apply = useCallback((data: RemoteState) => {
    const current = latest.current;
    if (current?.session === data.session && current.revision > data.revision) return;
    if (current && (current.session !== data.session || current.url !== data.url)) setSelectedKey(null);
    latest.current = data;
    setState(data);
    setLoading(false);
  }, []);

  useEffect(() => {
    if (!enabled) return;
    const controller = new AbortController();
    async function refresh() {
      try {
        const response = await request("/api/remote/state", { signal: controller.signal });
        if (!controller.signal.aborted) apply(await response.json());
      } catch (err) {
        if (controller.signal.aborted) return;
        setError(err instanceof Error ? err.message : "无法读取远程状态");
        setLoading(false);
      }
    }
    void refresh();
    const events = new EventSource("/api/remote/events");
    events.onmessage = (event) => {
      try { apply(JSON.parse(event.data)); } catch { setError("远程列表同步失败，请刷新重试。"); }
    };
    const timer = setInterval(() => void refresh(), 15_000);
    const onVisible = () => { if (document.visibilityState === "visible") void refresh(); };
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      controller.abort();
      events.close();
      clearInterval(timer);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [enabled, apply]);

  const files: WorkspaceFile[] = (state?.files ?? []).map((file) => ({
    ...file,
    peer: `remote:${state?.session}:${state?.url}`,
    source: "远程服务",
    downloadUrl: `/api/remote/files/${encodeURIComponent(file.id)}`,
  }));
  const selected = files.find((file) => fileKey(file) === selectedKey) ?? null;
  const busy = working || !!state?.busy;

  async function connect(address: string, token: string) {
    if (busy) return false;
    setWorking(true);
    setError("");
    try {
      const response = await request("/api/remote/connect", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ url: address.trim(), token }) });
      apply(await response.json());
      setSelectedKey(null);
      setSettingsOpen(false);
      return true;
    } catch (err) {
      setError(err instanceof Error ? err.message : "连接失败");
      return false;
    } finally { setWorking(false); }
  }

  async function remove() {
    if (!selected || busy || !state?.connected) return;
    if (!window.confirm(`永久删除远程文件“${selected.name}”？所有在线设备都会同步此更改。`)) return;
    setWorking(true);
    setError("");
    try {
      await request(fileUrl(selected), { method: "DELETE" });
      setSelectedKey(null);
      apply(await (await request("/api/remote/state")).json());
    } catch (err) { setError(err instanceof Error ? err.message : "删除失败"); }
    finally { setWorking(false); }
  }

  async function refresh() {
    apply(await (await request("/api/remote/state")).json());
  }

  return { state, files, selected, setSelectedKey, loading, error, busy, connect, remove, settingsOpen, setSettingsOpen, refresh };
}

export function RemoteConnection({ state, busy, onConnect }: {
  state: RemoteState | null;
  busy: boolean;
  onConnect: (address: string, token: string) => Promise<boolean>;
}) {
  const [address, setAddress] = useState(state?.url ?? "");
  const [token, setToken] = useState("");

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (await onConnect(address, token)) setToken("");
  }

  return (
    <form className="remote-connection" onSubmit={submit} aria-label="远程连接设置">
      <label htmlFor="remote-address">服务端地址</label>
      <input id="remote-address" type="url" required value={address} onChange={(event) => setAddress(event.target.value)} placeholder="https://example.workers.dev" disabled={busy} />
      <label htmlFor="remote-token">访问令牌</label>
      <input id="remote-token" type="password" autoComplete="off" value={token} onChange={(event) => setToken(event.target.value)} placeholder={state?.hasToken ? "留空使用已保存令牌" : "输入访问令牌"} disabled={busy} />
      <Button type="submit" variant="primary" disabled={busy}>{busy ? "正在连接…" : "连接并保存"}</Button>
    </form>
  );
}
