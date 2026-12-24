"use client";

import { createContext, useContext } from "react";
import { FilePreview, type WorkspaceFile } from "./lan-workspace";

export const WorkspacePreviewContext = createContext<WorkspaceFile | null>(null);

export default function WorkspacePreview() {
  const selected = useContext(WorkspacePreviewContext);
  return <FilePreview file={selected} />;
}
