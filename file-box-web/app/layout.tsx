import type { Metadata } from "next";
import WorkspaceShell from "./components/workspace-shell";
import "@cloudflare/kumo/styles/standalone";
import "./globals.css";

export const metadata: Metadata = {
  title: "File Box · 文件传输",
  description: "在设备之间上传和下载文件",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="zh-CN">
      <body>
        <div className="app-root">
          <WorkspaceShell>{children}</WorkspaceShell>
        </div>
      </body>
    </html>
  );
}
