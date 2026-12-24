"use client";

import { useCallback, useState, type ReactNode } from "react";
import { usePathname } from "next/navigation";
import Image from "next/image";
import appIcon from "../icon.png";
import { Icon } from "@iconify/react";
import downloadIcon from "@iconify-icons/tabler/download";
import settingsIcon from "@iconify-icons/tabler/settings";
import trashIcon from "@iconify-icons/tabler/trash";
import codeIcon from "@iconify-icons/tabler/code";
import { Button, LinkButton } from "@cloudflare/kumo/components/button";
import WorkspaceNavigation from "./workspace-navigation";
import { FileTypeIcon, fileKey, fileUrl, formatSize, useLanWorkspace } from "./lan-workspace";
import { RemoteConnection, useRemoteWorkspace } from "./remote-workspace";
import { WorkspacePreviewContext } from "./workspace-preview";
import WorkspaceUpload from "./workspace-upload";
import { WorkspaceEditorContext, type EditorDraft } from "./workspace-editor";

export default function WorkspaceShell({ children }: { children: ReactNode }) {
  const pathname = usePathname();
  const isLan = pathname === "/";
  const isRemote = pathname === "/remote";
  const lan = useLanWorkspace(isLan);
  const remote = useRemoteWorkspace(isRemote);
  const active = isLan ? lan : remote;
  const selected = active.selected;
  const files = active.files;
  const [editingPath, setEditingPath] = useState<string | null>(null);
  const editing = editingPath === pathname;
  function setEditing(value: boolean) { setEditingPath(value ? pathname : null); }
  const [editorUploading, setEditorUploading] = useState(false);
  const [drafts, setDrafts] = useState<Record<string, EditorDraft>>({});
  const draftKey = `${pathname}:new`;
  const draft = drafts[draftKey];
  const updateDraft = useCallback((next: EditorDraft) => {
    setDrafts((current) => ({ ...current, [draftKey]: next }));
  }, [draftKey]);
  const uploadDisabled = isLan ? !lan.node : !remote.state?.connected || remote.busy;
  const maxBytes = isRemote ? remote.state?.maxUploadBytes ?? 100_000_000 : 100_000_000;
  const canDelete = !editing && !!selected && (isLan ? selected.peer === null && !lan.deleting : !!remote.state?.connected && !remote.busy);
  const canDownload = !editing && !!selected && (isLan || !!remote.state?.connected);
  const devices = lan.node ? 1 + lan.node.peers.filter((peer) => peer.online).length : 0;

  function editorFile() {
    if (!draft) throw new Error("编辑器尚未准备好");
    const name = draft.name.trim();
    if (!name || /[\\/\u0000-\u001f\u007f]/.test(name)) throw new Error("请输入有效的文件名，不能包含路径或控制字符。");
    const mime: Record<string, string> = { json: "application/json", html: "text/html", css: "text/css", csv: "text/csv", md: "text/markdown", xml: "application/xml", js: "text/javascript" };
    return new File([draft.content], name, { type: `${mime[name.split(".").pop()?.toLowerCase() ?? ""] ?? "text/plain"};charset=utf-8` });
  }

  function toggleEditor() {
    if (!editing && !draft) updateDraft({ name: "未命名.txt", content: "" });
    setEditing(!editing);
  }

  async function editorUploaded() {
    setDrafts((current) => {
      const next = { ...current };
      delete next[draftKey];
      return next;
    });
    setEditing(false);
    await active.refresh();
  }

  return (
    <div className="workspace-shell">
      <header className="workspace-header">
        <div className="workspace-logo">
          <Image src={appIcon} alt="File Box" width={26} height={26} priority />
        </div>
        <div className="workspace-brand">
          <span className="workspace-title">{isLan ? "局域网" : "远程"}</span>
          {isLan && <span className="workspace-summary" title="设备数量包含本机">{lan.node ? `${devices} 台设备 · ${lan.files.length} 个文件` : "正在连接…"}</span>}
          {isRemote && <span className="workspace-summary">{remote.loading ? "正在连接…" : `${remote.state?.connected ? "已连接" : "未连接"} · ${files.length} 个文件`}</span>}
        </div>
        <div className="workspace-header-spacer">
          {(isLan || isRemote) && <>
            <div className="preview-file-info">
              {editing ? <><Icon icon={codeIcon} width={20} height={20} aria-hidden="true" /><input className="editor-file-name" aria-label="编辑文件名" value={draft?.name ?? ""} placeholder="未命名.txt" disabled={!draft || editorUploading} onChange={(event) => draft && updateDraft({ ...draft, name: event.target.value })} /><span className="preview-file-meta">{draft ? formatSize(new Blob([draft.content]).size) : "读取中…"} · 草稿</span></> : selected ? <><FileTypeIcon file={selected} /><span className="preview-file-name" title={selected.name}>{selected.name}</span><span className="preview-file-meta">{formatSize(selected.size)} · {selected.source}</span></> : <span className="workspace-summary">文件预览</span>}
            </div>
            <div className="preview-actions">
              <Button variant="ghost" shape="square" aria-label={isLan ? "删除共享文件" : "删除远程文件"} title={isLan && selected?.peer ? "只能删除本机共享文件" : "删除文件"} disabled={!canDelete} onClick={() => void active.remove()}>
                <Icon icon={trashIcon} width={18} height={18} aria-hidden="true" />
              </Button>
              {selected && canDownload ? <LinkButton variant="ghost" shape="square" href={fileUrl(selected)} download={selected.name} aria-label="下载文件" title="下载文件"><Icon icon={downloadIcon} width={18} height={18} aria-hidden="true" /></LinkButton> : <Button variant="ghost" shape="square" disabled aria-label="下载文件"><Icon icon={downloadIcon} width={18} height={18} aria-hidden="true" /></Button>}
            </div>
          </>}
        </div>
        <div className="workspace-display">
          {isRemote && <Button variant="ghost" shape="square" aria-label="远程连接设置" title="远程连接设置" aria-expanded={remote.settingsOpen || (!remote.loading && !remote.state?.connected)} onClick={() => remote.setSettingsOpen(!remote.settingsOpen)}><Icon icon={settingsIcon} width={18} height={18} aria-hidden="true" /></Button>}
        </div>
      </header>

      <aside className="workspace-rail" aria-label="主导航">
        <WorkspaceNavigation />
      </aside>
      <aside className="workspace-sidebar" aria-label="侧边栏">
        {(isLan || isRemote) && <>
          {isRemote && (remote.settingsOpen || (!remote.loading && !remote.state?.connected)) && <RemoteConnection key={`${remote.state?.session}:${remote.state?.url}`} state={remote.state} busy={remote.busy} onConnect={remote.connect} />}
          {active.error && <p className="workspace-error" role="alert">{active.error}</p>}
          {isLan && lan.node?.warning && <p className="workspace-error" role="alert">{lan.node.warning}</p>}
          {isRemote && remote.state?.message && <p className="file-list-empty" role="status">{remote.state.message}</p>}
          {isRemote && remote.state?.connected && <p className="remote-sync-state" role="status" title={remote.state.url}>{remote.state.realtimeConnected ? "实时同步中" : "已连接，正在恢复实时同步…"}</p>}
          {active.loading ? <p className="file-list-empty" role="status">正在读取文件…</p> : files.length === 0 ? <p className="file-list-empty">{isRemote && !remote.state?.connected ? "连接服务端后查看远程文件" : "暂无共享文件"}</p> : <ul className="file-list" aria-label={isLan ? "局域网文件" : "远程文件"}>
            {files.map((file) => <li key={fileKey(file)}><button type="button" className="file-list-item" aria-pressed={selected !== null && fileKey(selected) === fileKey(file)} onClick={() => { active.setSelectedKey(fileKey(file)); setEditing(false); }}>
              <span className="file-list-icon"><FileTypeIcon file={file} /></span>
              <span className="file-list-details"><span className="file-list-name" title={file.name}>{file.name}</span><span className="file-list-meta"><span>{formatSize(file.size)}</span><span className="file-list-source" title={file.source}>{file.source}</span></span></span>
            </button></li>)}
          </ul>}
        </>}
      </aside>

      <main className="workspace-main" aria-label="工作区">
        <WorkspacePreviewContext.Provider value={selected}>
          <WorkspaceEditorContext.Provider value={{ editing, draftKey, draft, uploading: editorUploading, update: updateDraft }}>
            {children}
          </WorkspaceEditorContext.Provider>
        </WorkspacePreviewContext.Provider>
      </main>

      <aside className="workspace-utilities" aria-label="工具栏">
        {(isLan || isRemote) && <>
          <WorkspaceUpload key={pathname} remote={isRemote} disabled={uploadDisabled} maxBytes={maxBytes} onUploaded={active.refresh} />
          <div className="utilities-divider" role="separator" />
          <Button variant="ghost" shape="square" aria-label="编辑器" title={editing ? "返回文件预览" : "新建文本文件"} aria-pressed={editing} disabled={editorUploading} onClick={toggleEditor}><Icon icon={codeIcon} width={20} height={20} aria-hidden="true" /></Button>
          <WorkspaceUpload key={`editor:${pathname}`} remote={isRemote} disabled={uploadDisabled || !editing || !draft} maxBytes={maxBytes} onUploaded={editorUploaded} getFile={editorFile} label="上传编辑内容" onUploadingChange={setEditorUploading} />
        </>}
      </aside>
    </div>
  );
}
