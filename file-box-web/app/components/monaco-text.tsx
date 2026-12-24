"use client";

import Editor, { loader } from "@monaco-editor/react";

// Keep the editor and its workers available without an external CDN.
loader.config({ paths: { vs: "/monaco/vs" } });

function languageFor(name: string) {
  const languages: Record<string, string> = {
    txt: "plaintext", md: "markdown", json: "json", js: "javascript", jsx: "javascript",
    ts: "typescript", tsx: "typescript", html: "html", css: "css", xml: "xml", svg: "xml",
    yaml: "yaml", yml: "yaml", py: "python", java: "java", sh: "shell", sql: "sql",
    kt: "kotlin", go: "go", rs: "rust", c: "c", h: "c", cpp: "cpp", toml: "ini", ini: "ini",
  };
  return languages[name.split(".").pop()?.toLowerCase() ?? ""] ?? "plaintext";
}

export default function MonacoText({ name, value, readOnly = false, onChange }: {
  name: string;
  value: string;
  readOnly?: boolean;
  onChange?: (value: string) => void;
}) {
  return <div className="monaco-text" aria-label={readOnly ? "文本预览" : "文本编辑器"}>
    <Editor
      height="100%"
      language={languageFor(name)}
      value={value}
      onChange={(text) => onChange?.(text ?? "")}
      theme="light"
      loading={<div className="preview-message">正在加载编辑器…</div>}
      options={{
        readOnly, domReadOnly: readOnly, automaticLayout: true,
        minimap: { enabled: false }, fontSize: 13, lineHeight: 24,
        padding: { top: 20, bottom: 20 }, scrollBeyondLastLine: false,
        wordWrap: "on", renderLineHighlight: readOnly ? "none" : "line",
        ariaLabel: readOnly ? "只读文本预览" : "编辑文件内容",
      }}
    />
  </div>;
}
