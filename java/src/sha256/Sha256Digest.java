// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Peter Yates

package sha256;

import com.jopdesign.hw.Sha256;
import com.jopdesign.sys.Const;

/**
 * A SHA-256 digest: on the accelerator, or in software.
 *
 * The accelerator holds one message's state. So one digest at a time may use it,
 * from its first update to its digest.
 */
public class Sha256Digest {

	/** The device, or null to hash in software. */
	private final Sha256 device;
	private final int[] hash;
	private final int[] block;

	private int words;			// of the block, so far
	private int word;			// the bytes of the next word, so far
	private int bytes;			// how many
	private int length;			// of the message, in bytes

	/** On the accelerator. */
	public Sha256Digest() {
		this(true);
	}

	/** On the accelerator, or in software if not hardware. */
	public Sha256Digest(boolean hardware) {
		device = hardware ? Sha256.getInstance() : null;
		hash = device == null ? new int[8] : null;
		block = device == null ? new int[64] : null;
		start();
	}

	private void start() {
		words = 0;
		word = 0;
		bytes = 0;
		length = 0;
		if (device != null) {
			device.control = Const.SHA256_CONTROL_START;
		} else {
			Sha256Block.start(hash);
		}
	}

	/** Adds n bytes of b, from off, to the message. */
	public void update(byte[] b, int off, int n) {
		length += n;
		int w = word;
		int have = bytes;
		for (int end = off + n; off < end; ++off) {
			w = w << 8 | b[off] & 0xff;
			if (++have == 4) {
				have = 0;
				put(w);
			}
		}
		word = w;
		bytes = have;
	}

	/** Adds n words of w, from off, each its top byte first: on the accelerator,
	 *  about six times as fast as bytes. The message so far must be whole words. */
	public void update(int[] w, int off, int n) {
		if (bytes != 0) throw new IllegalArgumentException();
		length += n << 2;
		if (device == null) {
			for (int end = off + n; off < end; ++off) put(w[off]);
			return;
		}
		int at = words;
		for (int end = off + n; off < end; ++off) {
			if (at == 0) idle();
			device.data = w[off];
			at = at + 1 & 15;
		}
		words = at;
	}

	private void put(int w) {
		if (device != null) {
			if (words == 0) idle();
			device.data = w;
			words = words + 1 & 15;
		} else {
			block[words] = w;
			if (++words == 16) {
				words = 0;
				Sha256Block.add(hash, block);
			}
		}
	}

	/** Until the block before is done: 65 clock cycles. */
	private void idle() {
		while ((device.status & Const.SHA256_STATUS_BUSY) != 0) ;
	}

	/** Ends the message: its digest is in out[0..7], each word its top byte first.
	 *  This is then ready for another message. */
	public void digest(int[] out) {
		int bits = length << 3;
		int high = length >>> 29;
		// A one bit, zeros, and the length in bits as the last two words of a block.
		int shift = 24 - (bytes << 3);
		put((bytes == 0 ? 0 : word << shift + 8) | 0x80 << shift);
		while (words != 14) put(0);
		put(high);
		put(bits);
		if (device != null) {
			idle();
			out[0] = device.digest0;
			out[1] = device.digest1;
			out[2] = device.digest2;
			out[3] = device.digest3;
			out[4] = device.digest4;
			out[5] = device.digest5;
			out[6] = device.digest6;
			out[7] = device.digest7;
		} else {
			for (int i = 0; i < 8; ++i) out[i] = hash[i];
		}
		start();
	}
}
