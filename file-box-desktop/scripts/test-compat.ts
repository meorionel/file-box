import { Glob } from "bun";
for (const test of new Glob("tests/*.test.mjs").scanSync(".")) {
 const child = Bun.spawn([process.execPath, "test", "--timeout", "30000", test], { stdout: "inherit", stderr: "inherit" });
 if (await child.exited) process.exit(1);
}
