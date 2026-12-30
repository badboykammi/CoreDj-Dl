package com.coredj.dl.net;

/** The Blood engine. Calls for one handle must not overlap; {@link Client} keeps them on one thread. */
public final class Core {
    static { System.loadLibrary("coredj"); }
    private Core() {}
    static native long create();
    static native void destroy(long h);
    static native byte[] event(long h, byte[] event);
    /** Whether a file's first bytes fit the format its name claimed: 0 MP3, 1 FLAC, 2 AIFF. */
    public static native boolean signature(int format, byte[] head);
}
