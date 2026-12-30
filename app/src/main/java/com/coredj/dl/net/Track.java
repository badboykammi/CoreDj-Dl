package com.coredj.dl.net;

/** One search result. Numbers are -1 when the source didn't say. */
public final class Track {
    public final String user, name, label;
    /** The path exactly as the source sent it. */
    public final byte[] raw;
    public final int format, bitrate, secs;
    public final long size, queue, speed, score;
    public final boolean free;

    public Track(String user, byte[] raw, String name, String label, int format, long size, int bitrate, int secs, boolean free, long queue, long speed, long score) {
        this.user = user; this.raw = raw; this.name = name; this.label = label; this.format = format; this.size = size;
        this.bitrate = bitrate; this.secs = secs; this.free = free; this.queue = queue; this.speed = speed; this.score = score;
    }
}
