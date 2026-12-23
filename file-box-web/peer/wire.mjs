// Java DataInputStream/DataOutputStream, matching Android's WireProtocol.kt.
export const MAX_FILES = 10_000;
export const validId = (id) => /^[a-zA-Z0-9-]{1,80}$/.test(id);

export function utf(value) {
  const bytes = [];
  // Java's modified UTF-8 encodes UTF-16 code units, including surrogate pairs.
  for (let i = 0; i < value.length; i++) {
    const code = value.charCodeAt(i);
    if (code > 0 && code < 0x80) bytes.push(code);
    else if (code < 0x800) bytes.push(0xc0 | (code >> 6), 0x80 | (code & 0x3f));
    else bytes.push(0xe0 | (code >> 12), 0x80 | ((code >> 6) & 0x3f), 0x80 | (code & 0x3f));
  }
  if (bytes.length > 65535) throw new Error("协议字符串过长");
  const result = Buffer.allocUnsafe(bytes.length + 2);
  result.writeUInt16BE(bytes.length);
  Buffer.from(bytes).copy(result, 2);
  return result;
}

export function decodeUTF(bytes) {
  const codes = [];
  for (let i = 0; i < bytes.length;) {
    const first = bytes[i++];
    if (first < 0x80) codes.push(first);
    else if ((first & 0xe0) === 0xc0) {
      const second = bytes[i++];
      if (second === undefined || (second & 0xc0) !== 0x80) throw new Error("无效的 modified UTF-8");
      codes.push(((first & 0x1f) << 6) | (second & 0x3f));
    } else if ((first & 0xf0) === 0xe0) {
      const second = bytes[i++], third = bytes[i++];
      if (second === undefined || third === undefined || (second & 0xc0) !== 0x80 || (third & 0xc0) !== 0x80) throw new Error("无效的 modified UTF-8");
      codes.push(((first & 15) << 12) | ((second & 63) << 6) | (third & 63));
    } else throw new Error("无效的 modified UTF-8");
  }
  // Avoid argument limits on unusually large protocol strings.
  return codes.map((code) => String.fromCharCode(code)).join("");
}

export function long(value) {
  const result = Buffer.alloc(8);
  result.writeBigInt64BE(BigInt(value));
  return result;
}

export const request = (command) => Buffer.concat([utf("FILEBOX/1"), utf(command)]);

export function catalog(files) {
  if (files.length > MAX_FILES) throw new Error("共享文件数量已达上限");
  const count = Buffer.alloc(4);
  count.writeInt32BE(files.length);
  return Buffer.concat([count, ...files.flatMap((file) => [utf(file.id), utf(file.name), long(file.size), utf(file.mime)])]);
}

export class WireReader {
  constructor(stream) {
    this.iterator = stream[Symbol.asyncIterator]();
    this.pending = Buffer.alloc(0);
  }

  async piece(max) {
    while (this.pending.length === 0) {
      const { done, value } = await this.iterator.next();
      if (done) throw new Error("连接中断，文件或目录未完整传输");
      this.pending = value;
    }
    const result = this.pending.subarray(0, max);
    this.pending = this.pending.subarray(result.length);
    return result;
  }

  async bytes(size) {
    const chunks = [];
    let remaining = size;
    while (remaining > 0) {
      const chunk = await this.piece(remaining);
      chunks.push(chunk);
      remaining -= chunk.length;
    }
    return Buffer.concat(chunks, size);
  }

  async utf() {
    const length = (await this.bytes(2)).readUInt16BE();
    return decodeUTF(await this.bytes(length));
  }

  async long() {
    const value = (await this.bytes(8)).readBigInt64BE();
    if (value > BigInt(Number.MAX_SAFE_INTEGER) || value < -1n) throw new Error("不支持的文件大小");
    return Number(value);
  }

  async catalog() {
    const count = (await this.bytes(4)).readInt32BE();
    if (count < 0 || count > MAX_FILES) throw new Error("无效的文件目录数量");
    const files = [];
    const seen = new Set();
    for (let i = 0; i < count; i++) {
      const file = { id: await this.utf(), name: await this.utf(), size: await this.long(), mime: await this.utf() };
      if (!validId(file.id) || seen.has(file.id) || file.name.length > 512 || file.mime.length > 255 || file.size < 0) throw new Error("无效的文件目录");
      seen.add(file.id);
      files.push(file);
    }
    return files;
  }

  async *chunks(size) {
    let remaining = size;
    while (remaining > 0) {
      const chunk = await this.piece(Math.min(remaining, 64 * 1024));
      remaining -= chunk.length;
      yield chunk;
    }
  }
}
