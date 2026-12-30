package com.coredj.dl.net;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** The little-endian layout shared with the engine. */
final class Wire {
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    Wire(int op) { out.write(op); }
    Wire u8(int x) { out.write(x); return this; }
    Wire u32(long x) { for (int i = 0; i < 32; i += 8) out.write((int) (x >> i)); return this; }
    Wire u64(long x) { for (int i = 0; i < 64; i += 8) out.write((int) (x >> i)); return this; }
    Wire raw(byte[] b, int off, int len) { out.write(b, off, len); return this; }
    Wire bytes(byte[] b) { return u32(b.length).raw(b, 0, b.length); }
    Wire str(String s) { return bytes(s.getBytes(StandardCharsets.UTF_8)); }
    byte[] done() { return out.toByteArray(); }

    static final class In {
        final ByteBuffer b;
        In(byte[] a, int off, int len) { b = ByteBuffer.wrap(a, off, len).slice().order(ByteOrder.LITTLE_ENDIAN); }
        int u8() { return b.get() & 255; }
        int i32() { return b.getInt(); }
        long u32() { return b.getInt() & 0xffffffffL; }
        long u64() { return b.getLong(); }
        byte[] bytes() { byte[] x = new byte[b.getInt()]; b.get(x); return x; }
        String str() { return new String(bytes(), StandardCharsets.UTF_8); }
    }
}
