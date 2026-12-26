// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Peter Yates

package sha256;

import com.jopdesign.sys.Const;
import com.jopdesign.sys.JVMHelp;
import com.jopdesign.sys.Native;

/** How long 64 KB takes: from bytes and from words, on the accelerator and in
 *  software. A board's numbers are the ones that count. */
public class Sha256Bench {

	static final int SIZE = 65536;

	static void wrInt(int n) {
		if (n >= 10) wrInt(n / 10);
		JVMHelp.wr('0' + n % 10);
	}

	static int[] first;
	static boolean ok = true;

	static void report(String what, int us, int[] digest) {
		JVMHelp.wr(what);
		wrInt(us);
		JVMHelp.wr(" us, ");
		wrInt((int) ((long) SIZE * 1000 / us));
		JVMHelp.wr(" KB/s\n");
		if (first == null) first = digest;
		for (int i = 0; i < 8; ++i) ok &= digest[i] == first[i];
	}

	static void measure(String what, Sha256Digest d, byte[] b, int[] w) {
		int[] out = new int[8];
		int t = Native.rd(Const.IO_US_CNT);
		if (b != null) {
			d.update(b, 0, b.length);
		} else {
			d.update(w, 0, w.length);
		}
		d.digest(out);
		report(what, Native.rd(Const.IO_US_CNT) - t, out);
	}

	public static void main(String[] args) {
		byte[] b = new byte[SIZE];
		int[] w = new int[SIZE / 4];
		for (int i = 0; i < w.length; ++i) {
			w[i] = i * 0x01030507;
			b[4 * i] = (byte) (w[i] >>> 24);
			b[4 * i + 1] = (byte) (w[i] >>> 16);
			b[4 * i + 2] = (byte) (w[i] >>> 8);
			b[4 * i + 3] = (byte) w[i];
		}
		JVMHelp.wr("Sha256Bench, 64 KB\n");
		measure("accelerator, words: ", new Sha256Digest(), null, w);
		measure("accelerator, bytes: ", new Sha256Digest(), b, null);
		measure("software, words:    ", new Sha256Digest(false), null, w);
		measure("software, bytes:    ", new Sha256Digest(false), b, null);
		JVMHelp.wr(ok ? "SHA256BENCH OK\n" : "SHA256BENCH FAIL\n");
	}
}
