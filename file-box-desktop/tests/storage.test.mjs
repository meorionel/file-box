import assert from "node:assert/strict";
import { mkdtemp, readdir, rm } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { after, describe, test } from "node:test";
import { deleteFile, downloadFile, listFiles, saveFile } from "../src/server/lib/storage.ts";

const directory = await mkdtemp(path.join(os.tmpdir(), "filebox-storage-test-"));
process.env.FILE_BOX_STORAGE_DIR = directory;

function request(name, body = new Uint8Array(), declared = body.byteLength) {
  return new Request(`http://localhost/api/files?name=${encodeURIComponent(name)}`, {
    method: "POST",
    headers: { "x-file-size": String(declared), "content-type": "application/octet-stream" },
    body,
  });
}

describe("local file storage", () => {
  after(async () => {
    await rm(directory, { recursive: true, force: true });
    delete process.env.FILE_BOX_STORAGE_DIR;
  });
  test("Chinese names, duplicate names, binary round trip and idempotent deletion", async () => {
    const content = new Uint8Array([0, 1, 128, 255]);
    const first = await saveFile(request("测试 '文件.txt", content));
    const second = await saveFile(request("测试 '文件.txt", content));
    assert.notEqual(first.id, second.id);
    assert.equal(first.name, "测试 '文件.txt");
    assert.equal(first.size, 4);
    assert.equal((await listFiles()).length, 2);
    const response = await downloadFile(first.id);
    assert.deepEqual(new Uint8Array(await response.arrayBuffer()), content);
    assert.match(response.headers.get("content-disposition"), /filename\*=UTF-8''/);
    assert.equal(response.headers.get("content-length"), "4");
    await deleteFile(first.id);
    await deleteFile(first.id);
    await assert.rejects(downloadFile(first.id), { status: 404 });
    await deleteFile(second.id);
  });

  test("empty files can be uploaded and downloaded", async () => {
    const file = await saveFile(request("empty.txt"));
    assert.equal(file.size, 0);
    assert.equal((await (await downloadFile(file.id)).arrayBuffer()).byteLength, 0);
    await deleteFile(file.id);
  });

  test("reject invalid names, traversal, oversized and missing length", async () => {
    for (const name of ["", "  ", "../escape", "a\\b", "a\nb", "中".repeat(513)]) {
      await assert.rejects(saveFile(request(name)), { status: 400 });
    }
    await assert.rejects(saveFile(request("large", new Uint8Array(), 100_000_001)), { status: 413 });
    await assert.rejects(saveFile(new Request("http://localhost/api/files?name=test", { method: "POST" })), { status: 411 });
    await assert.rejects(downloadFile("../escape"), { status: 404 });
    await assert.rejects(deleteFile("../escape"), { status: 404 });
  });

  test("mismatched lengths and interrupted streams leave no files", async () => {
    await assert.rejects(saveFile(request("short", new Uint8Array([1]), 2)), { status: 400 });
    await assert.rejects(saveFile(request("long", new Uint8Array([1, 2]), 1)), { status: 413 });
    const body = new ReadableStream({ start(controller) { controller.enqueue(new Uint8Array([1])); controller.error(new Error("disconnected")); } });
    await assert.rejects(saveFile(new Request("http://localhost/api/files?name=broken", { method: "POST", headers: { "x-file-size": "2" }, body, duplex: "half" })));
    assert.deepEqual(await listFiles(), []);
    assert.deepEqual(await readdir(directory), []);
  });

});
