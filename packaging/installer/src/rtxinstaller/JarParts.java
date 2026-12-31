package rtxinstaller;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Splits a full mod JAR into its own classes and the native runtime every build shares, and joins
 * them again, copying the compressed bytes untouched. Handles plain ZIPs below 4 GB, as the build writes.
 */
final class JarParts {
    private static final class Entry {
        byte[] header;
        String name;
        long offset;
        /** Local header, data and any descriptor. */
        long length;
    }

    private JarParts() {
    }

    private static List<Entry> read(RandomAccessFile file) throws IOException {
        int tailLength = (int) Math.min(file.length(), 65557);
        ByteBuffer tail = at(file, file.length() - tailLength, tailLength);
        int end = tailLength - 22;
        while (end >= 0 && tail.getInt(end) != 0x06054b50) end--;
        if (end < 0) throw new IOException(Tr.t("ZIP dañado", "Damaged ZIP"));
        int count = tail.getShort(end + 10) & 0xFFFF;
        long directory = tail.getInt(end + 16) & 0xFFFFFFFFL;
        ByteBuffer central = at(file, directory, tail.getInt(end + 12));
        List<Entry> entries = new ArrayList<>();
        for (int i = 0, p = 0; i < count; i++) {
            if (central.getInt(p) != 0x02014b50) throw new IOException(Tr.t("ZIP dañado", "Damaged ZIP"));
            int name = central.getShort(p + 28) & 0xFFFF;
            int size = 46 + name + (central.getShort(p + 30) & 0xFFFF) + (central.getShort(p + 32) & 0xFFFF);
            Entry entry = new Entry();
            entry.header = new byte[size];
            System.arraycopy(central.array(), p, entry.header, 0, size);
            entry.name = new String(central.array(), p + 46, name, StandardCharsets.UTF_8);
            entry.offset = central.getInt(p + 42) & 0xFFFFFFFFL;
            entries.add(entry);
            p += size;
        }
        entries.sort(Comparator.comparingLong(e -> e.offset));
        for (int i = 0; i < entries.size(); i++) {
            entries.get(i).length = (i + 1 < entries.size() ? entries.get(i + 1).offset : directory) - entries.get(i).offset;
        }
        return entries;
    }

    private static ByteBuffer at(RandomAccessFile file, long offset, int length) throws IOException {
        byte[] data = new byte[length];
        file.seek(offset);
        file.readFully(data);
        return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static void append(RandomAccessFile from, List<Entry> entries, RandomAccessFile to, List<byte[]> central)
            throws IOException {
        byte[] buffer = new byte[1 << 20];
        for (Entry entry : entries) {
            if (to.getFilePointer() > 0xFFFFFFFFL) throw new IOException(Tr.t("ZIP demasiado grande", "ZIP too large"));
            ByteBuffer.wrap(entry.header).order(ByteOrder.LITTLE_ENDIAN).putInt(42, (int) to.getFilePointer());
            central.add(entry.header);
            from.seek(entry.offset);
            for (long left = entry.length; left > 0; ) {
                int read = from.read(buffer, 0, (int) Math.min(left, buffer.length));
                if (read < 0) throw new EOFException(Tr.t("ZIP incompleto", "Incomplete ZIP"));
                to.write(buffer, 0, read);
                left -= read;
            }
        }
    }

    private static void finish(RandomAccessFile to, List<byte[]> central) throws IOException {
        long start = to.getFilePointer();
        for (byte[] header : central) to.write(header);
        long size = to.getFilePointer() - start;
        if (start > 0xFFFFFFFFL || central.size() > 0xFFFF) throw new IOException(Tr.t("ZIP demasiado grande", "ZIP too large"));
        ByteBuffer end = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
        end.putInt(0x06054b50).putInt(0).putShort((short) central.size()).putShort((short) central.size());
        end.putInt((int) size).putInt((int) start).putShort((short) 0);
        to.write(end.array());
    }

    static void merge(File thin, File payload, File output) throws IOException {
        output.delete();
        try (RandomAccessFile a = new RandomAccessFile(thin, "r");
             RandomAccessFile b = new RandomAccessFile(payload, "r");
             RandomAccessFile to = new RandomAccessFile(output, "rw")) {
            List<Entry> first = read(a);
            Set<String> names = new HashSet<>();
            for (Entry entry : first) names.add(entry.name);
            List<Entry> second = read(b);
            second.removeIf(entry -> names.contains(entry.name));
            List<byte[]> central = new ArrayList<>();
            append(a, first, to, central);
            append(b, second, to, central);
            finish(to, central);
        }
    }

    static void split(File jar, File thin, File payload) throws IOException {
        try (RandomAccessFile from = new RandomAccessFile(jar, "r")) {
            for (File target : new File[] {thin, payload}) {
                if (target == null) continue;
                List<Entry> part = read(from);
                part.removeIf(entry -> entry.name.startsWith("native/") != (target == payload));
                target.delete();
                try (RandomAccessFile to = new RandomAccessFile(target, "rw")) {
                    List<byte[]> central = new ArrayList<>();
                    append(from, part, to, central);
                    finish(to, central);
                }
            }
        }
    }
}
