"use client";

import { useCallback, useRef, useState, type ReactNode } from "react";
import { useLocation } from "react-router";

import appIcon from "../../../assets/toolbox-robot.png";
import { Icon } from "@iconify/react";
import downloadIcon from "@iconify-icons/tabler/download";
import settingsIcon from "@iconify-icons/tabler/settings";
import trashIcon from "@iconify-icons/tabler/trash";
import paperclipIcon from "@iconify-icons/tabler/paperclip";
import arrowUpIcon from "@iconify-icons/tabler/arrow-up";
import maximizeIcon from "@iconify-icons/tabler/maximize";
import { LayerDialog } from "@cloudflare/kumo/components/layer-dialog";
import WorkspaceChat from "./workspace-chat";
import codeIcon from "@iconify-icons/tabler/code";
import { Button, LinkButton } from "@cloudflare/kumo/components/button";
import WorkspaceNavigation from "./workspace-navigation";
import { FileTypeIcon, fileKey, fileUrl, formatSize, useLanWorkspace } from "./lan-workspace";
import { RemoteConnection, useRemoteWorkspace } from "./remote-workspace";
import { WorkspacePreviewContext } from "./workspace-preview";
import WorkspaceUpload, { type UploadHandle } from "./workspace-upload";
import { WorkspaceEditorContext, type EditorDraft } from "./workspace-editor";

export default function WorkspaceShell({ children }: { children: ReactNode }) {
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [dragging, setDragging] = useState(false);
  const [attachmentUploading, setAttachmentUploading] = useState(false);
  const [sentFiles, setSentFiles] = useState<Set<string>>(() => new Set());
  const attachments = useRef<UploadHandle>(null);
  const sender = useRef<UploadHandle>(null);
  const dragDepth = useRef(0);
  const pathname = useLocation().pathname;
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
  const transferKey = isRemote ? `${remote.state?.session}:${remote.state?.url}` : "lan";
  function markSent(id: string) { setSentFiles((current) => new Set(current).add(`${transferKey}:${id}`)); }
  const uploadDisabled = isLan ? !lan.node : !remote.state?.connected || remote.busy;
  const sending = editorUploading || attachmentUploading;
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
    <div className={`workspace-shell${selected || editing ? " has-preview" : ""}`}>
      <header className="workspace-header">
        <div className="workspace-logo">
          <img src={appIcon} alt="File Box" width={26} height={26} />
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
      </header>

      <aside className="workspace-rail" aria-label="主导航">
        <WorkspaceNavigation />
        <Button variant="ghost" shape="square" aria-label="设置" title="设置" onClick={() => setSettingsOpen(true)}><Icon icon={settingsIcon} width={20} height={20} aria-hidden="true" /></Button>
      </aside>
      <aside className="workspace-sidebar" aria-label="聊天">
        <div className="chat-history">
        {(isLan || isRemote) && <>
          {isRemote && !remote.loading && !remote.state?.connected && <div className="connection-prompt"><Button variant="secondary" onClick={() => setSettingsOpen(true)}>连接远程服务</Button></div>}
          {active.error && <p className="workspace-error" role="alert">{active.error}</p>}
          {isLan && lan.node?.warning && <p className="workspace-error" role="alert">{lan.node.warning}</p>}
          {isRemote && remote.state?.message && <p className="file-list-empty" role="status">{remote.state.message}</p>}
          {isRemote && remote.state?.connected && <p className="remote-sync-state" role="status" title={remote.state.url}>{remote.state.realtimeConnected ? "实时同步中" : "已连接，正在恢复实时同步…"}</p>}
          {active.loading ? <p className="file-list-empty" role="status">正在读取文件…</p> : files.length === 0 ? <div className="chat-empty"><Icon icon={paperclipIcon} width={28} height={28} aria-hidden="true" /><p>{isRemote && !remote.state?.connected ? "连接服务端后开始分享" : "发送第一个文件或消息"}</p><p>文件与文本，随时在设备间分享</p></div> : <WorkspaceChat files={files} selected={selected} isOwn={(file) => isLan ? file.peer === null : sentFiles.has(`${transferKey}:${file.id}`)} onSelect={(file) => { active.setSelectedKey(fileKey(file)); setEditing(false); }} />}
        </>}
        </div>
        <section className={`chat-composer${dragging ? " is-dragging" : ""}`} aria-label="发送消息或文件"
          onDragEnter={(event) => { if (event.dataTransfer.types.includes("Files")) { event.preventDefault(); dragDepth.current++; setDragging(true); } }}
          onDragOver={(event) => { if (event.dataTransfer.types.includes("Files")) { event.preventDefault(); event.dataTransfer.dropEffect = uploadDisabled || sending ? "none" : "copy"; } }}
          onDragLeave={(event) => { event.preventDefault(); if (--dragDepth.current <= 0) { dragDepth.current = 0; setDragging(false); } }}
          onDrop={(event) => { event.preventDefault(); dragDepth.current = 0; setDragging(false); if (!sending && !uploadDisabled) void attachments.current?.uploadFiles(Array.from(event.dataTransfer.files)); }}>
          <textarea aria-label="消息内容" placeholder={editing ? "正在右侧编辑文本…" : dragging ? "松开发送文件" : "发送消息，或将文件拖到这里"} value={draft?.content ?? ""} disabled={editing || sending} onChange={(event) => updateDraft({ name: draft?.name ?? "未命名.txt", content: event.target.value })} onKeyDown={(event) => { if (event.key === "Enter" && !event.shiftKey && !event.nativeEvent.isComposing) { event.preventDefault(); if (!uploadDisabled && !sending && draft?.content.trim()) sender.current?.trigger(); } }} />
          <div className="composer-actions">
            <Button variant="ghost" shape="square" aria-label={editing ? "收起文本编辑器" : "展开文本编辑器"} title={editing ? "收起文本编辑器" : "展开文本编辑器"} aria-pressed={editing} disabled={sending} onClick={toggleEditor}><Icon icon={maximizeIcon} width={20} height={20} aria-hidden="true" /></Button>
            <span className="composer-spacer" />
            <WorkspaceUpload key={`attachments:${pathname}`} ref={attachments} remote={isRemote} disabled={uploadDisabled || sending} maxBytes={maxBytes} onUploaded={active.refresh} label="添加文件" icon={paperclipIcon} onUploadingChange={setAttachmentUploading} onFileUploaded={markSent} />
            <WorkspaceUpload key={`send:${pathname}`} ref={sender} remote={isRemote} disabled={uploadDisabled || sending || !draft?.content.trim()} maxBytes={maxBytes} onUploaded={editorUploaded} getFile={editorFile} label="发送" icon={arrowUpIcon} onUploadingChange={setEditorUploading} onFileUploaded={markSent} />
          </div>
        </section>
      </aside>

      <main className="workspace-main" aria-label="工作区">
        <WorkspacePreviewContext.Provider value={selected}>
          <WorkspaceEditorContext.Provider value={{ editing, draftKey, draft, uploading: editorUploading, update: updateDraft }}>
            {children}
          </WorkspaceEditorContext.Provider>
        </WorkspacePreviewContext.Provider>
      </main>

      <LayerDialog.Root open={settingsOpen} onOpenChange={setSettingsOpen}>
        <LayerDialog.Content closeLabel="关闭设置">
          <LayerDialog.Title>设置</LayerDialog.Title>
          <LayerDialog.Description>查看设备信息与配置远程连接。</LayerDialog.Description>
          <LayerDialog.Body>
            <div className="workspace-settings">
              <h2>当前工作区</h2>
              <p>{isLan ? "局域网 · 自动发现同一网络内的设备" : "远程 · 通过服务端同步文件"}</p>
              {isLan && <><h2>本机设备</h2><p className="settings-device-name">{lan.node?.name ?? "正在连接…"}</p><p>{devices} 台在线设备 · 单个文件最大 {formatSize(maxBytes)}</p></>}
              {isRemote && <RemoteConnection key={`${remote.state?.session}:${remote.state?.url}`} state={remote.state} busy={remote.busy} onConnect={remote.connect} />}
              {active.error && <p className="workspace-error" role="alert">{active.error}</p>}
            </div>
          </LayerDialog.Body>
        </LayerDialog.Content>
      </LayerDialog.Root>
    </div>
  );
}
