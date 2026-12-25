"use client";

import { createContext, useContext } from "react";
import MonacoText from "./monaco-text";

export type EditorDraft = { name: string; content: string };
export const WorkspaceEditorContext = createContext<{
  editing: boolean;
  draftKey: string;
  draft: EditorDraft | undefined;
  uploading: boolean;
  update: (draft: EditorDraft) => void;
}>({ editing: false, draftKey: "", draft: undefined, uploading: false, update: () => {} });

export default function WorkspaceEditor() {
  const { draft, update, uploading } = useContext(WorkspaceEditorContext);
  if (!draft) return null;
  return <MonacoText name={draft.name} value={draft.content} readOnly={uploading} onChange={(content) => update({ ...draft, content })} />;
}
