package com.coredj.dl.net;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.util.List;

/** What {@link Client} needs from the app, and what it reports. Every call arrives on the network thread. */
public interface Host {
    int ASKING = 0, QUEUED = 1, ACTIVE = 2, DONE = 3, FAILED = 4;

    /** The partial file of a download, open for writing. */
    FileChannel partial(int download) throws IOException;
    /** A shared file, open for reading. */
    FileChannel shared(String path) throws IOException;

    void online();
    /** The server turned the login down. Trying again with the same details won't help. */
    void refused(String why);
    /** {@code retry} is false when reconnecting would fight another device for the account. */
    void offline(String why, boolean retry);
    void searchStarted(int token, String query, boolean wish);
    void results(int token, int offered, List<Track> tracks);
    void download(int id, int state, String why);
    void place(int id, int position);
    void progress(int id, long bytes);
    void privateMessage(String user, String text, long at);
    void roomMessage(String room, String user, String text);
    void rooms(List<String> names, List<Integer> users);
    void uploading(String user, String path);
    void notice(String text);
    void log(String line);
}
