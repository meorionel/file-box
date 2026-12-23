"use client";

import { useState } from "react";
import LanScreen from "./components/lan";
import RemoteScreen from "./components/remote";

export default function Home() {
  const [mode, setMode] = useState<"lan" | "remote">("lan");
  return (
    <main>
      <h1>File Box · 文件传输</h1>
      <nav aria-label="文件来源">
        <button type="button" aria-pressed={mode === "lan"} onClick={() => setMode("lan")}>局域网</button>{" "}
        <button type="button" aria-pressed={mode === "remote"} onClick={() => setMode("remote")}>远程</button>
      </nav>
      <div hidden={mode !== "lan"}><LanScreen /></div>
      <div hidden={mode !== "remote"}><RemoteScreen active={mode === "remote"} /></div>
    </main>
  );
}
