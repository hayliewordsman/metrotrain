package com.metrosuite.metrogram;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * Pure-Java zero-dependency ISO/IEC 18004 QR Code encoder (Versions 1..6, Byte mode, ECC Level L)
 * for scannable Telegram QR Login (tg://login?token=...) on Android 4.2.2 without external libraries.
 */
public class QrCodeView extends View {

    // Version 1..6 ECC-L tables: {dataCodewords, ecCodewordsPerBlock, numBlocks}
    private static final int[][] VER_SPEC = new int[][] {
        { 0, 0, 0 },
        { 19,  7, 1 }, // V1 (21x21): max 17 bytes
        { 34, 10, 1 }, // V2 (25x25): max 32 bytes
        { 55, 15, 1 }, // V3 (29x29): max 53 bytes
        { 80, 20, 1 }, // V4 (33x33): max 78 bytes
        { 108, 26, 1 },// V5 (37x37): max 106 bytes
        { 136, 18, 2 } // V6 (41x41): max 134 bytes (2 blocks of 68)
    };

    private static final int[][] ALIGN_CENTERS = new int[][] {
        {},
        {},
        { 6, 18 },
        { 6, 22 },
        { 6, 26 },
        { 6, 30 },
        { 6, 34 }
    };

    // Format info bits for ECC Level L (01) and Mask 0..7 (precomputed with 101010000010010 XOR mask)
    private static final int[] FORMAT_INFO_L = new int[] {
        0x77C4, 0x72F3, 0x7DAA, 0x789D, 0x662F, 0x6318, 0x6C41, 0x6976
    };

    private boolean[][] modules;
    private int size;
    private final Paint darkPaint = new Paint();
    private final Paint lightPaint = new Paint();

    public QrCodeView(Context context) {
        super(context);
        darkPaint.setColor(0xFF000000);
        lightPaint.setColor(0xFFFFFFFF);
    }

    public void setQrText(String text) {
        if (text == null || text.length() == 0) {
            modules = null;
            size = 0;
            invalidate();
            return;
        }
        try {
            modules = encode(text.getBytes("UTF-8"));
            size = modules != null ? modules.length : 0;
        } catch (Throwable t) {
            modules = null;
            size = 0;
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(0xFFFFFFFF);
        if (modules == null || size <= 0) return;
        int w = getWidth();
        int h = getHeight();
        int dim = Math.min(w, h);
        int quiet = 4;
        float cell = (float) dim / (float) (size + quiet * 2);
        float offX = (w - cell * size) / 2f;
        float offY = (h - cell * size) / 2f;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (modules[y][x]) {
                    canvas.drawRect(
                            offX + x * cell,
                            offY + y * cell,
                            offX + (x + 1) * cell + 0.5f,
                            offY + (y + 1) * cell + 0.5f,
                            darkPaint);
                }
            }
        }
    }

    public static boolean[][] encode(byte[] data) {
        int ver = -1;
        for (int v = 1; v <= 6; v++) {
            if (data.length <= VER_SPEC[v][0] - 2) {
                ver = v;
                break;
            }
        }
        if (ver < 0) return null;

        int dataCw = VER_SPEC[ver][0];
        int ecPerBlock = VER_SPEC[ver][1];
        int numBlocks = VER_SPEC[ver][2];

        // 1. Encode bit stream: Mode 0100 (Byte), 8-bit length, payload, terminator, pad bytes
        byte[] codewords = new byte[dataCw];
        int bitPos = 0;
        bitPos = appendBits(codewords, bitPos, 0x4, 4);
        bitPos = appendBits(codewords, bitPos, data.length, 8);
        for (byte b : data) {
            bitPos = appendBits(codewords, bitPos, b & 0xFF, 8);
        }
        int totalBits = dataCw * 8;
        int term = Math.min(4, totalBits - bitPos);
        bitPos += term;
        while (bitPos % 8 != 0) bitPos++;
        int bytePos = bitPos / 8;
        int[] pad = new int[] { 0xEC, 0x11 };
        int pi = 0;
        while (bytePos < dataCw) {
            codewords[bytePos++] = (byte) pad[pi++ & 1];
        }

        // 2. Reed-Solomon ECC per block + interleaving
        int blockDataLen = dataCw / numBlocks;
        byte[][] dBlocks = new byte[numBlocks][blockDataLen];
        byte[][] eBlocks = new byte[numBlocks][ecPerBlock];
        for (int b = 0; b < numBlocks; b++) {
            System.arraycopy(codewords, b * blockDataLen, dBlocks[b], 0, blockDataLen);
            eBlocks[b] = rsCompute(dBlocks[b], ecPerBlock);
        }
        byte[] allBytes = new byte[dataCw + ecPerBlock * numBlocks];
        int idx = 0;
        for (int i = 0; i < blockDataLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                allBytes[idx++] = dBlocks[b][i];
            }
        }
        for (int i = 0; i < ecPerBlock; i++) {
            for (int b = 0; b < numBlocks; b++) {
                allBytes[idx++] = eBlocks[b][i];
            }
        }

        // 3. Build function patterns
        int sz = 17 + ver * 4;
        boolean[][] grid = new boolean[sz][sz];
        boolean[][] isFunc = new boolean[sz][sz];

        drawFinder(grid, isFunc, 0, 0);
        drawFinder(grid, isFunc, sz - 7, 0);
        drawFinder(grid, isFunc, 0, sz - 7);

        // Timing patterns
        for (int i = 8; i < sz - 8; i++) {
            boolean dark = (i % 2 == 0);
            grid[6][i] = dark; isFunc[6][i] = true;
            grid[i][6] = dark; isFunc[i][6] = true;
        }
        // Dark module
        grid[sz - 8][8] = true;
        isFunc[sz - 8][8] = true;

        // Alignment patterns
        int[] centers = ALIGN_CENTERS[ver];
        for (int cy : centers) {
            for (int cx : centers) {
                if ((cx == 6 && cy == 6) || (cx == 6 && cy == sz - 7) || (cx == sz - 7 && cy == 6)) continue;
                drawAlignment(grid, isFunc, cx, cy);
            }
        }

        // Reserve format info areas
        for (int i = 0; i <= 8; i++) {
            isFunc[8][i] = true;
            isFunc[i][8] = true;
        }
        for (int i = sz - 8; i < sz; i++) {
            isFunc[8][i] = true;
            isFunc[i][8] = true;
        }

        // 4. Place data bits in upward/downward zig-zag columns
        int bitIdx = 0;
        int totalStreamBits = allBytes.length * 8;
        for (int right = sz - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            boolean upward = (((sz - 1 - right) / 2) % 2 == 0);
            for (int v = 0; v < sz; v++) {
                int y = upward ? (sz - 1 - v) : v;
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    if (!isFunc[y][x]) {
                        boolean bit = false;
                        if (bitIdx < totalStreamBits) {
                            bit = ((allBytes[bitIdx >> 3] >> (7 - (bitIdx & 7))) & 1) != 0;
                        }
                        grid[y][x] = bit;
                        bitIdx++;
                    }
                }
            }
        }

        // 5. Pick best mask 0..7 (simple penalty: balance + runs)
        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        boolean[][] bestGrid = null;
        for (int mask = 0; mask < 8; mask++) {
            boolean[][] cand = new boolean[sz][sz];
            for (int y = 0; y < sz; y++) {
                for (int x = 0; x < sz; x++) {
                    boolean val = grid[y][x];
                    if (!isFunc[y][x] && maskBit(mask, x, y)) val = !val;
                    cand[y][x] = val;
                }
            }
            writeFormatInfo(cand, mask);
            int pen = computePenalty(cand);
            if (pen < bestPenalty) {
                bestPenalty = pen;
                bestMask = mask;
                bestGrid = cand;
            }
        }
        return bestGrid;
    }

    private static int appendBits(byte[] buf, int bitPos, int val, int len) {
        for (int i = len - 1; i >= 0; i--) {
            if (((val >> i) & 1) != 0) {
                buf[bitPos >> 3] |= (byte) (1 << (7 - (bitPos & 7)));
            }
            bitPos++;
        }
        return bitPos;
    }

    private static void drawFinder(boolean[][] g, boolean[][] f, int ox, int oy) {
        int sz = g.length;
        for (int dy = -1; dy <= 7; dy++) {
            for (int dx = -1; dx <= 7; dx++) {
                int x = ox + dx, y = oy + dy;
                if (x < 0 || y < 0 || x >= sz || y >= sz) continue;
                f[y][x] = true;
                boolean border = (dx == 0 || dx == 6 || dy == 0 || dy == 6) && dx >= 0 && dx <= 6 && dy >= 0 && dy <= 6;
                boolean center = dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4;
                g[y][x] = border || center;
            }
        }
    }

    private static void drawAlignment(boolean[][] g, boolean[][] f, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int x = cx + dx, y = cy + dy;
                f[y][x] = true;
                g[y][x] = (Math.max(Math.abs(dx), Math.abs(dy)) != 1);
            }
        }
    }

    private static boolean maskBit(int mask, int x, int y) {
        switch (mask) {
            case 0: return ((x + y) % 2) == 0;
            case 1: return (y % 2) == 0;
            case 2: return (x % 3) == 0;
            case 3: return ((x + y) % 3) == 0;
            case 4: return (((y / 2) + (x / 3)) % 2) == 0;
            case 5: return ((x * y) % 2) + ((x * y) % 3) == 0;
            case 6: return ((((x * y) % 2) + ((x * y) % 3)) % 2) == 0;
            default: return ((((x + y) % 2) + ((x * y) % 3)) % 2) == 0;
        }
    }

    private static void writeFormatInfo(boolean[][] g, int mask) {
        int sz = g.length;
        int bits = FORMAT_INFO_L[mask];
        // Bit 0..5 -> (8,0..5), bit 6 -> (8,7), bit 7 -> (8,8), bit 8 -> (7,8), bit 9..14 -> (5..0,8)
        int[] xs1 = new int[] { 8, 8, 8, 8, 8, 8, 8, 8, 7, 5, 4, 3, 2, 1, 0 };
        int[] ys1 = new int[] { 0, 1, 2, 3, 4, 5, 7, 8, 8, 8, 8, 8, 8, 8, 8 };
        for (int i = 0; i < 15; i++) {
            boolean dark = ((bits >> i) & 1) != 0;
            g[ys1[i]][xs1[i]] = dark;
            if (i < 8) {
                g[8][sz - 1 - i] = dark;
            } else {
                g[sz - 15 + i][8] = dark;
            }
        }
    }

    private static int computePenalty(boolean[][] g) {
        int sz = g.length;
        int pen = 0;
        int dark = 0;
        for (int y = 0; y < sz; y++) {
            int run = 1;
            for (int x = 0; x < sz; x++) {
                if (g[y][x]) dark++;
                if (x > 0) {
                    if (g[y][x] == g[y][x - 1]) run++;
                    else { if (run >= 5) pen += 3 + (run - 5); run = 1; }
                }
            }
            if (run >= 5) pen += 3 + (run - 5);
        }
        for (int x = 0; x < sz; x++) {
            int run = 1;
            for (int y = 1; y < sz; y++) {
                if (g[y][x] == g[y - 1][x]) run++;
                else { if (run >= 5) pen += 3 + (run - 5); run = 1; }
            }
            if (run >= 5) pen += 3 + (run - 5);
        }
        for (int y = 0; y < sz - 1; y++) {
            for (int x = 0; x < sz - 1; x++) {
                boolean b = g[y][x];
                if (b == g[y][x + 1] && b == g[y + 1][x] && b == g[y + 1][x + 1]) pen += 3;
            }
        }
        int total = sz * sz;
        pen += Math.abs(dark * 20 - total * 10) / total * 10;
        return pen;
    }

    private static byte[] rsCompute(byte[] data, int ecLen) {
        int[] gen = new int[ecLen + 1];
        gen[0] = 1;
        int root = 1;
        for (int i = 0; i < ecLen; i++) {
            for (int j = i + 1; j >= 1; j--) {
                gen[j] = gen[j] ^ gfMul(gen[j - 1], root);
            }
            root = gfMul(root, 2);
        }
        int[] rem = new int[ecLen];
        for (byte b : data) {
            int factor = (b & 0xFF) ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, ecLen - 1);
            rem[ecLen - 1] = 0;
            for (int j = 0; j < ecLen; j++) {
                rem[j] ^= gfMul(gen[j + 1], factor);
            }
        }
        byte[] out = new byte[ecLen];
        for (int i = 0; i < ecLen; i++) out[i] = (byte) rem[i];
        return out;
    }

    private static int gfMul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >> 7) * 0x11D);
            z ^= ((y >> i) & 1) * x;
        }
        return z;
    }
}
