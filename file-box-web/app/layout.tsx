import type { Metadata } from "next";

export const metadata: Metadata = {
  title: "File Box · 文件传输",
  description: "在设备之间上传和下载文件",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="zh-CN">
      <body>{children}</body>
    </html>
  );
}
