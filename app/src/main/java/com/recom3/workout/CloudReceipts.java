package com.recom3.workout;

import java.io.*;

/** Separate server receipts: an ICE3 phone receipt is never promoted into cloud storage. */
final class CloudReceipts {
    static final class Record {
        final String owner, hash, flight;
        final int revision;
        Record(String owner, String hash, int revision, String flight) {
            this.owner = owner; this.hash = hash; this.revision = revision; this.flight = flight;
        }
    }
    private final File directory;
    CloudReceipts(File files) { directory = new File(files, "web-results"); }
    private File file(String id) throws IOException {
        if (!id.matches("[a-f0-9-]{36}") || !java.util.UUID.fromString(id).toString().equals(id)) throw new IOException("Invalid result ID");
        return new File(directory, id + ".receipt");
    }
    synchronized Record read(String id) throws IOException {
        File file = file(id); SyncFiles.recover(file);
        if (!file.exists()) return null;
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(SyncFiles.read(file, 256)));
        if (in.readInt() != 1) throw new IOException("Unknown web receipt");
        Record result = new Record(in.readUTF(), in.readUTF(), in.readInt(), in.readUTF());
        if (!result.owner.matches("[1-9][0-9]{0,9}") || !result.hash.matches("(?:[a-f0-9]{64})?")
                || !result.flight.matches("(?:[a-f0-9]{64})?") || result.revision < 0
                || (result.revision == 0) != result.hash.isEmpty() || in.available() != 0) throw new IOException("Invalid web receipt");
        return result;
    }
    synchronized Record begin(String id, String hash, String owner) throws IOException {
        Record old = read(id);
        if (old != null && (!old.owner.equals(owner) || !old.flight.isEmpty() && !old.flight.equals(hash)))
            throw new IOException("Web account or uncertain revision conflict");
        Record next = new Record(owner, old == null ? "" : old.hash, old == null ? 0 : old.revision, hash);
        write(id, next); return next;
    }
    synchronized void confirm(String id, String hash, String owner, int revision) throws IOException {
        Record old = read(id);
        if (old == null || !old.owner.equals(owner) || !old.flight.equals(hash)) throw new IOException("Stale web receipt");
        write(id, new Record(owner, hash, revision, ""));
        Record saved = read(id);
        if (!saved.owner.equals(owner) || !saved.hash.equals(hash) || saved.revision != revision || !saved.flight.isEmpty())
            throw new IOException("Web receipt readback failed");
    }
    synchronized boolean confirmed(String id, String hash) throws IOException {
        Record old = read(id); return old != null && old.hash.equals(hash) && old.flight.isEmpty();
    }
    private void write(String id, Record value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(); DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(1); out.writeUTF(value.owner); out.writeUTF(value.hash); out.writeInt(value.revision); out.writeUTF(value.flight); out.close();
        SyncFiles.write(file(id), bytes.toByteArray());
    }
}
