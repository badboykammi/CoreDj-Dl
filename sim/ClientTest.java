import com.coredj.dl.net.*;
import java.io.*; import java.nio.channels.FileChannel; import java.nio.file.*; import java.security.MessageDigest; import java.util.*; import java.util.concurrent.*;

/** Runs the app's own network client against Nicotine+ through sim/server.py. */
public class ClientTest {
    static class H implements Host {
        final String name; final Map<String, Path> shares = new HashMap<>(); final Map<Integer, Path> parts = new ConcurrentHashMap<>();
        final List<String> ev = new CopyOnWriteArrayList<>(); final List<Track> tracks = new CopyOnWriteArrayList<>(); volatile int offered;
        final Map<Integer, Long> bytes = new ConcurrentHashMap<>();
        H(String n) { name = n; }
        public FileChannel partial(int d) throws IOException { return FileChannel.open(parts.get(d), StandardOpenOption.CREATE, StandardOpenOption.WRITE); }
        public FileChannel shared(String p) throws IOException { return FileChannel.open(shares.get(p)); }
        public void online() { ev.add("online"); } public void refused(String w) { ev.add("refused " + w); }
        public void offline(String w, boolean r) { ev.add("offline " + w + " " + r); }
        public void searchStarted(int t, String q, boolean w) { ev.add("search " + q + " " + w); }
        public void results(int t, int o, List<Track> l) { offered += o; tracks.addAll(l); }
        public void download(int i, int s, String w) { ev.add("dl " + i + " " + s + " " + w); }
        public void place(int i, int p) { ev.add("place " + i + " " + p); } public void progress(int i, long b) { bytes.put(i, b); }
        public void privateMessage(String u, String t, long a) { ev.add("msg " + u + " " + t); } public void roomMessage(String r, String u, String t) { ev.add("room " + r + " " + u + " " + t); }
        public void rooms(List<String> n, List<Integer> u) { ev.add("rooms " + n); } public void uploading(String u, String p) { ev.add("up " + u); }
        public void notice(String t) { ev.add("notice " + t); } public void log(String l) { System.out.println("LOG " + name + " " + l); }
        void wait(String p) throws Exception { until(() -> ev.stream().anyMatch(e -> e.startsWith(p)), p); }
        void until(Callable<Boolean> c, String what) throws Exception { for (int i = 0; i < 1500; i++) { if (c.call()) return; Thread.sleep(20); } throw new Exception(name + " waited for " + what + ": " + ev); }
        Track find(String s) { for (Track t : tracks) if (t.name.contains(s)) return t; return null; }
    }
    static String sha(Path p) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))); }
    static void ok(String s) { System.out.println("PASS " + s); }
    static void same(Path a, Path b) throws Exception { if (!sha(a).equals(sha(b))) throw new Exception("differs: " + a); }
    public static void main(String[] a) throws Exception {
        int port = Integer.parseInt(a[0]); Path share = Path.of("share/Afro"), out = Path.of("out"); Files.createDirectories(out);
        H bad = new H("bad"); new Client(bad, "127.0.0.1", port).login("x1", "bad"); bad.wait("refused Wrong"); ok("wrong password");
        H h = new H("app"); Client c = new Client(h, "127.0.0.1", port); c.login("app", "pw"); h.wait("online");
        c.search("test artist"); h.until(() -> h.tracks.size() >= 4, "results");
        if (h.tracks.size() != 4 || h.offered != 9) throw new Exception(h.offered + " " + h.tracks.size()); ok("search: 9 offered, 4 kept");
        int id = 1; for (Track t : h.tracks) { Path p = out.resolve("j_" + t.name); h.parts.put(id, p); c.download(id, t.user, t.raw, t.size, 0); id++; }
        for (int i = 1; i < id; i++) h.wait("dl " + i + " 3"); for (Track t : h.tracks) { same(out.resolve("j_" + t.name), share.resolve(t.name));
            if (!Core.signature(t.format, Arrays.copyOf(Files.readAllBytes(share.resolve(t.name)), 65536))) throw new Exception("sig " + t.name); }
        ok("4 downloads at once, SHA-256 identical, signatures valid");
        c.search("big room"); h.until(() -> h.find("Big Room") != null, "big"); Track big = h.find("Big Room"); Path p = out.resolve("j_big"); Files.deleteIfExists(p); h.parts.put(50, p);
        c.download(50, big.user, big.raw, big.size, 0); h.wait("dl 50 2"); CountDownLatch l = new CountDownLatch(1); c.cancel(50, l::countDown); l.await(); long at = Files.exists(p) ? Files.size(p) : 0;
        if (at >= big.size) throw new Exception("finished before the pause"); h.parts.put(51, p); c.download(51, big.user, big.raw, big.size, at); h.wait("dl 51 3"); same(p, share.resolve("Big Room.aiff")); ok("paused at " + at + " of " + big.size + ", resumed, identical");
        H s = new H("sharer"); Client sc = new Client(s, "127.0.0.1", port); sc.login("jshare", "pw"); s.wait("online"); String sp = "DJ\\Closing Set.aiff"; s.shares.put(sp, share.resolve("Big Room.aiff")); sc.share(Map.of(sp, big.size));
        Thread.sleep(300); c.search("closing set"); h.until(() -> h.find("Closing") != null, "share"); Track t = h.find("Closing"); h.parts.put(60, out.resolve("j_up")); c.download(60, t.user, t.raw, t.size, 0); h.wait("dl 60 3"); same(out.resolve("j_up"), share.resolve("Big Room.aiff")); s.wait("up app"); ok("upload from a share, identical");
        c.message("jshare", "yo"); s.wait("msg app yo"); ok("chat");
        c.join("djs"); Thread.sleep(200); sc.join("djs"); Thread.sleep(200); c.say("djs", "hi all"); s.wait("room djs app hi all"); ok("chat room");
        c.disconnect(); h.wait("offline"); c.login("app", "pw"); h.until(() -> h.ev.stream().filter("online"::equals).count() == 2, "reconnect"); ok("reconnect");
    }
}
