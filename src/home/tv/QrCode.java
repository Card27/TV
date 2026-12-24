package home.tv;

/**
 * Makes a QR code for a short web address. Always "version 3-L": 29 by 29 squares, up to 53 characters,
 * which leaves out everything that bigger codes need.
 */
final class QrCode {
    static final int SIZE = 29, MAX_LENGTH = 53;
    private static final int DATA = 55, CHECK = 15;

    /** dark[y][x] */
    final boolean[][] dark = new boolean[SIZE][SIZE];
    /** Squares that are part of the pattern, not of the message. */
    private final boolean[][] fixed = new boolean[SIZE][SIZE];

    QrCode(String text) {
        if (text.length() > MAX_LENGTH) throw new IllegalArgumentException("Too long for this QR code");
        drawPatterns();
        drawMessage(withCheck(encode(text)));
    }

    /** 4 bits for "bytes", 8 for the length, the text, then padding. */
    private static int[] encode(String text) {
        int[] data = new int[DATA];
        int at = 0;
        at = append(data, at, 4, 4);
        at = append(data, at, text.length(), 8);
        for (int i = 0; i < text.length(); i++) at = append(data, at, text.charAt(i) & 0xFF, 8);
        // The 4 zero bits that end the message also bring it to a whole byte.
        int next = (at + 4) / 8;
        for (int pad = 0xEC; next < DATA; next++, pad ^= 0xEC ^ 0x11) data[next] = pad;
        return data;
    }

    private static int append(int[] data, int at, int value, int bits) {
        for (int i = bits - 1; i >= 0; i--, at++) data[at / 8] |= (value >> i & 1) << (7 - at % 8);
        return at;
    }

    /** Adds the Reed-Solomon bytes that let a phone read a partly blurred code. */
    private static int[] withCheck(int[] data) {
        int[] divisor = new int[CHECK];
        divisor[CHECK - 1] = 1;
        int root = 1;
        for (int i = 0; i < CHECK; i++) {
            for (int j = 0; j < CHECK; j++) {
                divisor[j] = multiply(divisor[j], root) ^ (j + 1 < CHECK ? divisor[j + 1] : 0);
            }
            root = multiply(root, 2);
        }
        int[] rest = new int[CHECK];
        for (int value : data) {
            int factor = value ^ rest[0];
            System.arraycopy(rest, 1, rest, 0, CHECK - 1);
            rest[CHECK - 1] = 0;
            for (int j = 0; j < CHECK; j++) rest[j] ^= multiply(divisor[j], factor);
        }
        int[] all = new int[DATA + CHECK];
        System.arraycopy(data, 0, all, 0, DATA);
        System.arraycopy(rest, 0, all, DATA, CHECK);
        return all;
    }

    private static int multiply(int a, int b) {
        int result = 0;
        for (int i = 7; i >= 0; i--) {
            result = result << 1 ^ (result >> 7) * 0x11D;
            result ^= (b >> i & 1) * a;
        }
        return result;
    }

    private void drawPatterns() {
        for (int i = 0; i < SIZE; i++) {
            set(6, i, i % 2 == 0);
            set(i, 6, i % 2 == 0);
        }
        drawCorner(3, 3);
        drawCorner(SIZE - 4, 3);
        drawCorner(3, SIZE - 4);
        for (int y = -2; y <= 2; y++) {
            for (int x = -2; x <= 2; x++) set(22 + x, 22 + y, Math.max(Math.abs(x), Math.abs(y)) != 1);
        }
        // Says "level L, mask 0", twice.
        int format = 0x77C4;
        for (int i = 0; i < 15; i++) {
            boolean on = (format >> i & 1) != 0;
            if (i < 6) set(8, i, on);
            else if (i < 8) set(8, i + 1, on);
            else if (i == 8) set(7, 8, on);
            else set(14 - i, 8, on);
            if (i < 8) set(SIZE - 1 - i, 8, on);
            else set(8, SIZE - 15 + i, on);
        }
        set(8, SIZE - 8, true);
    }

    private void drawCorner(int centerX, int centerY) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = centerX + dx, y = centerY + dy, ring = Math.max(Math.abs(dx), Math.abs(dy));
                if (x >= 0 && x < SIZE && y >= 0 && y < SIZE) set(x, y, ring != 2 && ring != 4);
            }
        }
    }

    private void set(int x, int y, boolean on) {
        dark[y][x] = on;
        fixed[y][x] = true;
    }

    /** Fills the free squares in pairs of columns, from the right, going up and down in turn. */
    private void drawMessage(int[] bytes) {
        int bit = 0;
        boolean up = true;
        for (int right = SIZE - 1; right > 0; right -= 2, up = !up) {
            if (right == 6) right--;
            for (int step = 0; step < SIZE; step++) {
                int y = up ? SIZE - 1 - step : step;
                for (int x = right; x > right - 2; x--) {
                    if (fixed[y][x]) continue;
                    boolean on = bit < bytes.length * 8 && (bytes[bit / 8] >> (7 - bit % 8) & 1) != 0;
                    bit++;
                    dark[y][x] = on ^ (x + y) % 2 == 0;
                }
            }
        }
    }
}
