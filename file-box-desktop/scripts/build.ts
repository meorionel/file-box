import { build } from "vite";
import { prepareIcons } from "./icons";
export async function buildFrontend() {
 await import("./prepare-monaco.mjs");
 const icon = await prepareIcons();
 await build();
 return icon;
}
if (import.meta.main) await buildFrontend();
