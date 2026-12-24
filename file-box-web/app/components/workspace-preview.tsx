"use client";

import { createContext, useContext } from "react";
import { FilePreview, type WorkspaceFile } from "./lan-workspace";
import WorkspaceEditor, { WorkspaceEditorContext } from "./workspace-editor";

export const WorkspacePreviewContext = createContext<WorkspaceFile | null>(null);

export default function WorkspacePreview() {
  const selected = useContext(WorkspacePreviewContext);
  const editor = useContext(WorkspaceEditorContext);
  if (editor.editing) return <WorkspaceEditor key={editor.draftKey} />;
  return <FilePreview file={selected} />;
}
