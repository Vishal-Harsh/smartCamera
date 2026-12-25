package in.smartcamera.photo;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Checks the primary RAW strips of the thumbnail-free DNG written by Pro capture. */
final class StagedDng {
    private static final int STRIP_OFFSETS = 273;
    private static final int STRIP_BYTE_COUNTS = 279;
    private static final int DNG_VERSION = 50706;

    static boolean complete(File file) throws IOException {
        try (var input = new RandomAccessFile(file, "r")) {
            int marker = input.readUnsignedShort();
            if (marker != 0x4949 && marker != 0x4d4d) return false;
            ByteOrder order = marker == 0x4949 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN;
            var header = read(input, 6, order);
            if (header.getShort() != 42) return false;
            long directory = Integer.toUnsignedLong(header.getInt());
            if (directory < 8) return false;
            input.seek(directory);
            int entries = Short.toUnsignedInt(read(input, 2, order).getShort());
            long dataStart = directory + 2L + 12L * entries + 4;
            if (dataStart > input.length()) return false;
            boolean dng = false;
            long[] offsets = null, sizes = null;
            for (int i = 0; i < entries; i++) {
                input.seek(directory + 2L + 12L * i);
                var entry = read(input, 12, order);
                int tag = Short.toUnsignedInt(entry.getShort());
                int type = entry.getShort();
                int count = entry.getInt();
                if (tag == DNG_VERSION) dng = type == 1 && count == 4 && entry.get() == 1;
                if (tag == STRIP_OFFSETS) offsets = values(input, entry, type, count);
                if (tag == STRIP_BYTE_COUNTS) sizes = values(input, entry, type, count);
            }
            if (!dng || offsets == null || sizes == null || offsets.length != sizes.length) return false;
            for (int i = 0; i < offsets.length; i++) {
                if (offsets[i] < dataStart || sizes[i] == 0 || offsets[i] + sizes[i] > input.length()) return false;
                dataStart = offsets[i] + sizes[i];
            }
            return true;
        } catch (EOFException e) {
            return false;
        }
    }

    private static long[] values(RandomAccessFile input, ByteBuffer entry, int type, int count) throws IOException {
        int size = type == 3 ? 2 : type == 4 ? 4 : 0;
        if (size == 0 || count <= 0 || count > 65536) return null;
        int bytes = count * size;
        if (bytes > 4) {
            input.seek(Integer.toUnsignedLong(entry.getInt()));
            entry = read(input, bytes, entry.order());
        }
        long[] values = new long[count];
        for (int i = 0; i < count; i++) {
            values[i] = size == 2 ? Short.toUnsignedLong(entry.getShort()) : Integer.toUnsignedLong(entry.getInt());
        }
        return values;
    }

    private static ByteBuffer read(RandomAccessFile input, int size, ByteOrder order) throws IOException {
        byte[] bytes = new byte[size];
        input.readFully(bytes);
        return ByteBuffer.wrap(bytes).order(order);
    }
}
