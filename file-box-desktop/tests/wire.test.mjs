import assert from "node:assert/strict";
import { Readable } from "node:stream";
import { test } from "node:test";
import { catalog, decodeUTF, long, request, utf, WireReader } from "../src/server/peer/wire.mjs";

test("Java modified UTF-8 uses two bytes for NUL and six for supplementary characters", () => {
  const encoded = utf("中文\0😀");
  assert.equal(encoded.toString("hex"), "000ee4b8ade69687c080eda0bdedb880");
  assert.equal(decodeUTF(encoded.subarray(2)), "中文\0😀");
  assert.equal(request("GET").toString("hex"), "000946494c45424f582f310003474554");
  assert.throws(() => decodeUTF(Buffer.from([0xe0, 0x80])));
});

test("fragmented/coalesced catalogs preserve 64-bit file lengths and stream payloads", async () => {
  const file = { id: "abc-123", name: "文件😀", size: 5_000_000_000, mime: "text/plain" };
  const bytes = Buffer.concat([catalog([file]), catalog([]), long(4), Buffer.from([0, 127, 128, 255])]);
  const reader = new WireReader(Readable.from([...bytes].map((byte) => Buffer.from([byte]))));
  assert.deepEqual(await reader.catalog(), [file]);
  assert.deepEqual(await reader.catalog(), []);
  assert.equal(await reader.long(), 4);
  const chunks = [];
  for await (const chunk of reader.chunks(4)) chunks.push(chunk);
  assert.deepEqual(Buffer.concat(chunks), Buffer.from([0, 127, 128, 255]));
});

test("reject bad catalog counts, IDs, duplicate IDs and truncated file payloads", async () => {
  for (const count of [-1, 10001]) {
    const bytes = Buffer.alloc(4); bytes.writeInt32BE(count);
    await assert.rejects(new WireReader(Readable.from([bytes])).catalog());
  }
  const file = { id: "../escape", name: "bad", size: 1, mime: "x" };
  await assert.rejects(new WireReader(Readable.from([catalog([file])])).catalog());
  file.id = "same";
  await assert.rejects(new WireReader(Readable.from([catalog([file, file])])).catalog());
  await assert.rejects(async () => {
    for await (const chunk of new WireReader(Readable.from([Buffer.from([1])])).chunks(2)) assert.equal(chunk.length, 1);
  });
});
