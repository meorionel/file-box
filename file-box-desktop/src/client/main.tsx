import React from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter, Routes, Route } from "react-router";
import WorkspaceShell from "./components/workspace-shell";
import WorkspacePreview from "./components/workspace-preview";
import "@cloudflare/kumo/styles/standalone";
import "./styles.css";
createRoot(document.getElementById("root")!).render(<BrowserRouter><div className="app-root"><WorkspaceShell><Routes><Route path="/" element={<WorkspacePreview />} /><Route path="/remote" element={<WorkspacePreview />} /></Routes></WorkspaceShell></div></BrowserRouter>);
