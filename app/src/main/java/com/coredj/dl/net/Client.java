package com.coredj.dl.net;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Runs the engine: one thread owns every socket and open file, and carries out what the engine asks.
 * Public methods may be called from any thread.
 */
public final class Client implements Runnable {
    private static final int SERVER = 0;
    private static final int MAX_CONNS = 400;
    private static final long CONNECT_MS = 15_000, PEER_IDLE_MS = 90_000, FILE_IDLE_MS = 60_000, PROGRESS_MS = 400;

    private static final class Conn {
        int id;
        SocketChannel ch;
        SelectionKey key;
        boolean open;
        long active;
        final ArrayDeque<ByteBuffer> out = new ArrayDeque<>();
        FileChannel file;
        /** Set while receiving. */
        int download = -1;
        /** Set while sending. */
        int upload = -1;
        ByteBuffer chunk;
        boolean sent;
        long at, size, reported;
    }

    private final Host host;
    private final String serverOverride;
    private final int portOverride;
    private final Selector selector;
    private final long core;
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    private final Map<Integer, Conn> conns = new HashMap<>();
    private final ByteBuffer in = ByteBuffer.allocateDirect(256 * 1024);
    private final long born = System.nanoTime();
    private ServerSocketChannel listener;
    private int port, nextAccepted = Integer.MIN_VALUE;
    private volatile boolean stop;

    public Client(Host host) throws IOException { this(host, null, 0); }

    /** The address override lets tests stand in for the real server. */
    public Client(Host host, String server, int serverPort) throws IOException {
        this.host = host;
        serverOverride = server;
        portOverride = serverPort;
        selector = Selector.open();
        core = Core.create();
        if (core == 0) throw new IOException("The engine could not start.");
        listen();
        Thread t = new Thread(this, "soulseek");
        t.setDaemon(true);
        t.start();
    }

    private void listen() throws IOException {
        for (int p : new int[] {2234, 2235, 2236, 0}) {
            ServerSocketChannel s = ServerSocketChannel.open();
            try {
                s.bind(new InetSocketAddress(p));
                s.configureBlocking(false);
                s.register(selector, SelectionKey.OP_ACCEPT);
                listener = s;
                port = s.socket().getLocalPort();
                return;
            } catch (IOException busy) {
                s.close();
                if (p == 0) throw busy;
            }
        }
    }

    // Commands.

    public void login(String user, String password) { post(() -> feed(new Wire(1).str(user).str(password).u32(port))); }
    public void search(String query) { post(() -> feed(new Wire(8).str(query))); }
    public void stopSearch(int token) { post(() -> feed(new Wire(9).u32(token))); }
    public void download(int id, String user, byte[] raw, long size, long from) {
        post(() -> feed(new Wire(10).u32(id).str(user).bytes(raw).u64(size).u64(from)));
    }
    /** Stops a download. {@code then} runs once nothing will write to its file any more. */
    public void cancel(int id, Runnable then) { post(() -> { feed(new Wire(11).u32(id)); then.run(); }); }
    public void message(String user, String text) { post(() -> feed(new Wire(13).str(user).str(text))); }
    public void join(String room) { post(() -> feed(new Wire(14).str(room))); }
    public void leave(String room) { post(() -> feed(new Wire(15).str(room))); }
    public void say(String room, String text) { post(() -> feed(new Wire(16).str(room).str(text))); }
    public void wish(String query, boolean on) { post(() -> feed(new Wire(on ? 17 : 18).str(query))); }
    public void share(Map<String, Long> files) {
        Wire w = new Wire(19).u32(files.size());
        for (Map.Entry<String, Long> f : files.entrySet()) w.str(f.getKey()).u64(f.getValue()).u32(0).u32(0);
        post(() -> feed(w));
    }
    /** Drops the server connection, for example when the user signs out. */
    public void disconnect() { post(() -> { Conn c = conns.get(SERVER); if (c != null) lost(c); }); }
    public void shutdown() { stop = true; selector.wakeup(); }

    private void post(Runnable r) { tasks.add(r); selector.wakeup(); }

    private long now() { return (System.nanoTime() - born) / 1_000_000; }

    // The loop.

    @Override public void run() {
        long nextTick = 0;
        try {
            while (!stop) {
                selector.select(Math.max(1, nextTick - now()));
                for (Runnable r; (r = tasks.poll()) != null; ) r.run();
                List<SelectionKey> ready = new ArrayList<>(selector.selectedKeys());
                selector.selectedKeys().clear();
                for (SelectionKey k : ready) if (k.isValid()) handle(k);
                if (now() >= nextTick) {
                    nextTick = now() + 1000;
                    feed(new Wire(7).u64(now()));
                    sweep();
                }
            }
        } catch (IOException | RuntimeException e) {
            host.log("Network loop stopped: " + e);
            host.offline("The app's network engine stopped. Restart the app.", false);
        } finally {
            for (Conn c : new ArrayList<>(conns.values())) close(c);
            try { listener.close(); selector.close(); } catch (IOException ignored) { }
            Core.destroy(core);
        }
    }

    private void handle(SelectionKey k) {
        if (k.isAcceptable()) { accept(); return; }
        Conn c = (Conn) k.attachment();
        try {
            if (k.isConnectable() && c.ch.finishConnect()) {
                c.open = true;
                c.active = now();
                c.ch.setOption(StandardSocketOptions.SO_KEEPALIVE, true);
                interest(c);
                feed(new Wire(2).u32(c.id));
            }
            if (k.isValid() && k.isReadable()) read(c);
            if (k.isValid() && k.isWritable()) write(c);
        } catch (IOException e) {
            lost(c);
        }
    }

    private void accept() {
        try {
            for (SocketChannel ch; (ch = listener.accept()) != null; ) {
                if (conns.size() >= MAX_CONNS) { ch.close(); continue; }
                Conn c = new Conn();
                c.id = nextAccepted++;
                if (nextAccepted >= 0) nextAccepted = Integer.MIN_VALUE;
                c.ch = ch;
                c.open = true;
                c.active = now();
                ch.configureBlocking(false);
                c.key = ch.register(selector, SelectionKey.OP_READ, c);
                conns.put(c.id, c);
                feed(new Wire(6).u32(c.id));
            }
        } catch (IOException e) {
            host.log("Couldn't accept a connection: " + e.getMessage());
        }
    }

    private void interest(Conn c) {
        if (!c.key.isValid()) return;
        if (!c.open) { c.key.interestOps(SelectionKey.OP_CONNECT); return; }
        boolean sending = !c.out.isEmpty() || c.upload >= 0 && !c.sent;
        c.key.interestOps(SelectionKey.OP_READ | (sending ? SelectionKey.OP_WRITE : 0));
    }

    private void read(Conn c) throws IOException {
        // Bounded, so one fast download can't starve the rest.
        for (int i = 0; i < 4 && conns.get(c.id) == c; i++) {
            in.clear();
            if (c.download >= 0) in.limit((int) Math.min(in.capacity(), c.size - c.at));
            int n = c.download >= 0 && c.at >= c.size ? 0 : c.ch.read(in);
            if (n < 0) { ended(c); return; }
            if (n > 0) c.active = now();
            in.flip();
            if (c.download >= 0) {
                try {
                    while (in.hasRemaining()) c.at += c.file.write(in, c.at);
                } catch (IOException full) {
                    host.log("Couldn't save: " + full.getMessage());
                    host.notice("Couldn't save the download. Check your free storage.");
                    finishDownload(c);
                    return;
                }
                boolean done = c.at >= c.size;
                if (done || now() >= c.reported + PROGRESS_MS) { c.reported = now(); host.progress(c.download, c.at); }
                if (done) { finishDownload(c); return; }
            } else if (n > 0 && c.upload < 0) {
                byte[] b = new byte[n];
                in.get(b);
                feed(new Wire(4).u32(c.id).raw(b, 0, n));
            }
            if (n <= 0) return;
        }
    }

    private void finishDownload(Conn c) {
        int id = c.download;
        long at = c.at;
        c.download = -1;
        try { c.file.force(false); } catch (IOException ignored) { }
        close(c);
        feed(new Wire(12).u32(id).u64(at));
    }

    private void write(Conn c) throws IOException {
        while (!c.out.isEmpty()) {
            ByteBuffer b = c.out.peek();
            c.ch.write(b);
            c.active = now();
            if (b.hasRemaining()) return;
            c.out.poll();
        }
        if (c.upload >= 0 && !c.sent) {
            for (int i = 0; i < 4; i++) {
                if (!c.chunk.hasRemaining()) {
                    c.chunk.clear();
                    int n = c.at >= c.size ? -1 : c.file.read(c.chunk, c.at);
                    c.chunk.flip();
                    if (n <= 0) {
                        // Let the receiver close first, or the last bytes could be lost.
                        c.sent = true;
                        c.ch.shutdownOutput();
                        int up = c.upload;
                        interest(c);
                        feed(new Wire(20).u32(up));
                        return;
                    }
                    c.at += n;
                }
                c.ch.write(c.chunk);
                c.active = now();
                if (c.chunk.hasRemaining()) return;
            }
        }
        interest(c);
    }

    private void ended(Conn c) {
        if (c.download >= 0) finishDownload(c); else lost(c);
    }

    /** The other side went away, or never answered. */
    private void lost(Conn c) {
        if (conns.get(c.id) != c) return;
        if (c.download >= 0) { finishDownload(c); return; }
        int up = c.sent ? -1 : c.upload;
        close(c);
        feed(new Wire(5).u32(c.id));
        if (up >= 0) feed(new Wire(20).u32(up));
    }

    private void close(Conn c) {
        conns.remove(c.id, c);
        try { if (c.ch != null) c.ch.close(); } catch (IOException ignored) { }
        try { if (c.file != null) c.file.close(); } catch (IOException ignored) { }
    }

    private void sweep() {
        long t = now();
        for (Conn c : new ArrayList<>(conns.values())) {
            boolean transfer = c.download >= 0 || c.upload >= 0;
            long limit = !c.open ? CONNECT_MS : transfer ? FILE_IDLE_MS : c.id == SERVER ? Long.MAX_VALUE : PEER_IDLE_MS;
            if (t - c.active > limit) lost(c);
        }
    }

    // Engine actions.

    private void feed(Wire event) {
        byte[] acts = Core.event(core, event.done());
        if (acts == null) return;
        Wire.In all = new Wire.In(acts, 0, acts.length);
        while (all.b.hasRemaining()) {
            int len = all.i32();
            int at = all.b.position();
            all.b.position(at + len);
            carryOut(new Wire.In(acts, at, len));
        }
    }

    private void carryOut(Wire.In a) {
        switch (a.u8()) {
            case 1: dial(a.i32(), a.str(), a.i32()); break;
            case 2: {
                Conn c = conns.get(a.i32());
                if (c == null) break;
                byte[] b = new byte[a.b.remaining()];
                a.b.get(b);
                c.out.add(ByteBuffer.wrap(b));
                interest(c);
                break;
            }
            case 3: {
                Conn c = conns.get(a.i32());
                if (c != null) close(c);
                break;
            }
            case 4: receive(a.i32(), a.i32(), a.u64(), a.u64()); break;
            case 5: send(a.i32(), a.i32(), a.str(), a.str(), a.u64(), a.u64()); break;
            case 6: host.online(); break;
            case 7: {
                String why = a.str();
                Conn c = conns.get(SERVER);
                if (c != null) close(c);
                host.refused(why);
                break;
            }
            case 8: host.searchStarted(a.i32(), a.str(), a.u8() != 0); break;
            case 9: results(a); break;
            case 10: host.download(a.i32(), a.u8(), a.str()); break;
            case 11: host.place(a.i32(), a.i32()); break;
            case 12: { String u = a.str(), t = a.str(); host.privateMessage(u, t, a.u32()); break; }
            case 13: { String r = a.str(), u = a.str(); host.roomMessage(r, u, a.str()); break; }
            case 14: {
                int n = a.i32();
                List<String> names = new ArrayList<>(n);
                List<Integer> users = new ArrayList<>(n);
                for (int i = 0; i < n; i++) { names.add(a.str()); users.add(a.i32()); }
                host.rooms(names, users);
                break;
            }
            case 15: { String why = a.str(); host.offline(why, !why.contains("somewhere else")); break; }
            case 16: host.notice(a.str()); break;
            default: break;
        }
    }

    private void results(Wire.In a) {
        int token = a.i32();
        String user = a.str();
        int offered = a.i32(), n = a.i32();
        List<Track> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            byte[] raw = a.bytes();
            String name = a.str(), label = a.str();
            int format = a.u8();
            long size = a.u64();
            int bitrate = a.i32(), secs = a.i32();
            boolean free = a.u8() != 0;
            long queue = a.u32(), speed = a.u32();
            list.add(new Track(user, raw, name, label, format, size, bitrate, secs, free, queue, speed, a.u64()));
        }
        host.results(token, offered, list);
    }

    private void dial(int id, String name, int p) {
        if (id != SERVER) {
            if (conns.size() >= MAX_CONNS) { post(() -> feed(new Wire(3).u32(id))); return; }
            connect(id, new InetSocketAddress(name, p));
            return;
        }
        // Looking up the server's name can block, so it happens elsewhere.
        String target = serverOverride != null ? serverOverride : name;
        int tp = serverOverride != null ? portOverride : p;
        Thread t = new Thread(() -> {
            InetSocketAddress to;
            try { to = new InetSocketAddress(InetAddress.getByName(target), tp); } catch (IOException e) { to = null; }
            InetSocketAddress found = to;
            post(() -> { if (found == null) feed(new Wire(3).u32(id)); else connect(id, found); });
        }, "soulseek-lookup");
        t.setDaemon(true);
        t.start();
    }

    private void connect(int id, InetSocketAddress to) {
        Conn old = conns.get(id);
        if (old != null) close(old);
        Conn c = new Conn();
        c.id = id;
        c.active = now();
        try {
            c.ch = SocketChannel.open();
            c.ch.configureBlocking(false);
            conns.put(id, c);
            boolean up = c.ch.connect(to);
            c.key = c.ch.register(selector, up ? SelectionKey.OP_READ : SelectionKey.OP_CONNECT, c);
            if (up) { c.open = true; post(() -> feed(new Wire(2).u32(id))); }
        } catch (IOException | RuntimeException e) {
            close(c);
            post(() -> feed(new Wire(3).u32(id)));
        }
    }

    private void receive(int id, int download, long from, long size) {
        Conn c = conns.get(id);
        if (c == null) { post(() -> feed(new Wire(12).u32(download).u64(from))); return; }
        try {
            c.file = host.partial(download);
            c.download = download;
            c.at = from;
            c.size = size;
        } catch (IOException e) {
            host.log("Couldn't open the partial file: " + e.getMessage());
            close(c);
            post(() -> feed(new Wire(12).u32(download).u64(from)));
        }
    }

    private void send(int id, int upload, String user, String path, long from, long size) {
        Conn c = conns.get(id);
        try {
            if (c == null) throw new IOException("the receiver left");
            c.file = host.shared(path);
            c.upload = upload;
            c.at = from;
            c.size = size;
            c.chunk = ByteBuffer.allocateDirect(128 * 1024);
            c.chunk.limit(0);
            interest(c);
            host.uploading(user, path);
        } catch (IOException e) {
            host.log("Couldn't send a shared file: " + e.getMessage());
            if (c != null) close(c);
            post(() -> { feed(new Wire(5).u32(id)); feed(new Wire(20).u32(upload)); });
        }
    }
}
