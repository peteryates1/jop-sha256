// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Peter Yates

package sha256;

import com.jopdesign.hw.Sha256;
import com.jopdesign.sys.Const;
import com.jopdesign.sys.JVMHelp;
import com.jopdesign.sys.Native;

/**
 * The accelerator through its driver and through Sha256Digest. Each line is a
 * decision and never a time, so JopSim, the RTL and a board print the same, and
 * the verdict carries the number of checks.
 */
public class Sha256Test {

	static final int[] EMPTY = {
		0xe3b0c442, 0x98fc1c14, 0x9afbf4c8, 0x996fb924, 0x27ae41e4, 0x649b934c, 0xa495991b, 0x7852b855,
	};
	static final int[] ABC = {
		0xba7816bf, 0x8f01cfea, 0x414140de, 0x5dae2223, 0xb00361a3, 0x96177a9c, 0xb410ff61, 0xf20015ad,
	};
	static final int[] TWO_BLOCKS = {
		0x248d6a61, 0xd20638b8, 0xe5c02693, 0x0c3e6039, 0xa33ce459, 0x64ff2167, 0xf6ecedd4, 0x19db06c1,
	};
	static final int[] THOUSAND_A = {
		0x41edece4, 0x2d63e8d9, 0xbf515a9b, 0xa6932e1c, 0x20cbc9f5, 0xa5d13464, 0x5adb5db1, 0xb9737ea3,
	};

	static int checks;
	static boolean allOk = true;
	static volatile int runs;

	static class Done implements Runnable {
		public void run() {
			runs++;
		}
	}

	static void judge(String what, boolean ok) {
		++checks;
		JVMHelp.wr(what);
		JVMHelp.wr(ok ? " ok\n" : " FAIL\n");
		if (!ok) allOk = false;
	}

	static void wrInt(int n) {
		if (n >= 10) wrInt(n / 10);
		JVMHelp.wr('0' + n % 10);
	}

	static boolean same(int[] a, int[] b) {
		for (int i = 0; i < 8; ++i) {
			if (a[i] != b[i]) return false;
		}
		return true;
	}

	static byte[] bytes(String s) {
		byte[] b = new byte[s.length()];
		for (int i = 0; i < b.length; ++i) b[i] = (byte) s.charAt(i);
		return b;
	}

	static int[] hash(Sha256Digest d, byte[] b) {
		int[] out = new int[8];
		d.update(b, 0, b.length);
		d.digest(out);
		return out;
	}

	public static void main(String[] args) {

		JVMHelp.wr("Sha256Test\n");
		Sha256 device = Sha256.getInstance();
		if (device == null) {
			JVMHelp.wr("SHA256 FAIL: this build has none\n");
			return;
		}
		Sha256Digest hard = new Sha256Digest();
		Sha256Digest soft = new Sha256Digest(false);
		byte[] two = bytes("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq");
		byte[] a = new byte[1000];
		for (int i = 0; i < a.length; ++i) a[i] = 'a';

		judge("empty", same(hash(hard, new byte[0]), EMPTY));
		judge("abc", same(hash(hard, bytes("abc")), ABC));
		judge("two blocks", same(hash(hard, two), TWO_BLOCKS));
		judge("1000 a's", same(hash(hard, a), THOUSAND_A));
		judge("in software", same(hash(soft, bytes("abc")), ABC) && same(hash(soft, a), THOUSAND_A));

		// In pieces, of every length up to a block and a bit.
		int[] out = new int[8];
		int off = 0;
		for (int n = 0; off < a.length; ++n) {
			int len = off + n > a.length ? a.length - off : n;
			hard.update(a, off, len);
			off += len;
		}
		hard.digest(out);
		judge("in pieces", same(out, THOUSAND_A));

		// Hardware and software agree, on messages neither was written for.
		int r = 0x12345678;
		int[] w = new int[40];
		boolean ok = true;
		for (int n = 0; n <= w.length; ++n) {
			for (int i = 0; i < n; ++i) {
				r ^= r << 13;
				r ^= r >>> 17;
				r ^= r << 5;
				w[i] = r;
			}
			int[] h = new int[8];
			hard.update(w, 0, n);
			hard.digest(h);
			soft.update(w, 0, n);
			soft.digest(out);
			ok &= same(h, out);
		}
		judge("41 messages of words, as software has them", ok);

		// The interrupt, at the number Const.java gives it: one for each block.
		JVMHelp.addInterruptHandler(Const.INT_SHA256, new Done());
		Native.wr(1, Const.IO_INTCLEARALL);
		Native.wr(1 << Const.INT_SHA256, Const.IO_INTMASK);
		Native.wr(1, Const.IO_INT_ENA);
		hash(hard, two);
		judge("no interrupt unless enabled", runs == 0);
		device.intEnable = Const.SHA256_INT_ENABLE_DONE;
		ok = same(hash(hard, two), TWO_BLOCKS);
		for (int i = 0; i < 200; ++i) ;
		judge("an interrupt for each block", ok && runs == 2);
		device.intEnable = 0;
		Native.wr(0, Const.IO_INT_ENA);

		judge("no word was lost", (device.status & Const.SHA256_STATUS_OVERRUN) == 0);

		JVMHelp.wr(allOk ? "SHA256 OK " : "SHA256 FAIL ");
		wrInt(checks);
		JVMHelp.wr(" checks\n");
	}
}
