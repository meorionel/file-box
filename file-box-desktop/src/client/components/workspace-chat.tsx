"use client";

import { useEffect, useRef } from "react";
import { FileTypeIcon, fileKey, formatSize, type WorkspaceFile } from "./lan-workspace";

export function messageTime(file: WorkspaceFile) {
  const time = file.uploadedAt ? Date.parse(file.uploadedAt) : NaN;
  return Number.isFinite(time) ? time : null;
}

export function showMessageTime(current: number | null, previous: number | null) {
  return current !== null && (previous === null || current - previous > 5 * 60_000);
}

export default function WorkspaceChat({ files, selected, onSelect, isOwn }: {
  files: WorkspaceFile[];
  selected: WorkspaceFile | null;
  onSelect: (file: WorkspaceFile) => void;
  isOwn: (file: WorkspaceFile) => boolean;
}) {
  const end = useRef<HTMLDivElement>(null);
  // Older peer catalogs have no timestamps; keep those in their original order.
  const ordered = files.map((file, index) => ({ file, index, time: messageTime(file) }))
    .sort((a, b) => a.time === null || b.time === null ? (a.time === null ? b.time === null ? a.index - b.index : -1 : 1) : a.time - b.time || a.index - b.index);
  const lastKey = ordered.length ? fileKey(ordered[ordered.length - 1].file) : "";
  useEffect(() => { end.current?.scrollIntoView({ block: "end" }); }, [lastKey]);

  return <>
    <ol className="chat-messages" aria-label="文件聊天记录">
      {ordered.map(({ file, time }, index) => {
        const own = isOwn(file);
        const previous = index > 0 ? ordered[index - 1].time : null;
        return <li key={fileKey(file)} className={`chat-message${own ? " chat-message-own" : ""}`}>
          {showMessageTime(time, previous) && <time className="chat-time" dateTime={file.uploadedAt}>{new Intl.DateTimeFormat("zh-CN", { month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", hour12: false }).format(time!)}</time>}
          <span className="chat-source" title={file.source}>{own ? "本机电脑" : file.source}</span>
          <button type="button" className="chat-file" aria-pressed={selected !== null && fileKey(selected) === fileKey(file)} onClick={() => onSelect(file)} aria-label={`预览 ${file.name}`}>
            <span className="chat-file-icon"><FileTypeIcon file={file} /></span>
            <span className="chat-file-details"><span className="chat-file-name" title={file.name}>{file.name}</span><span className="chat-file-size">{formatSize(file.size)}</span></span>
          </button>
        </li>;
      })}
    </ol>
    <div ref={end} />
  </>;
}
