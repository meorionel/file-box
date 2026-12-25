import "./prepare-monaco.mjs";
import { build } from "vite";
import { prepareIcons } from "./icons";
await prepareIcons();
await build();
