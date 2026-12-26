// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Peter Yates

package sha256;

import com.jopdesign.sys.Const;
import com.jopdesign.tools.SimDevice;

/** The accelerator in JopSim. A block is hashed when its 16th word is written,
 *  so BUSY is never seen and no word is lost. */
public class Sha256Sim implements SimDevice {

	private final int[] hash = new int[8];
	private final int[] block = new int[64];
	private int words;
	private int intEnable;

	public Sha256Sim() {
		Sha256Block.start(hash);
	}

	public int read(int reg) {
		if (reg >= Const.SHA256_REG_DIGEST0) return hash[reg - Const.SHA256_REG_DIGEST0];
		return reg == Const.SHA256_REG_INT_ENABLE ? intEnable : 0;
	}

	public boolean write(int reg, int val) {
		switch (reg) {
		case Const.SHA256_REG_CONTROL:
			if ((val & Const.SHA256_CONTROL_START) != 0) {
				Sha256Block.start(hash);
				words = 0;
			}
			break;
		case Const.SHA256_REG_INT_ENABLE:
			intEnable = val & Const.SHA256_INT_ENABLE_DONE;
			break;
		case Const.SHA256_REG_DATA:
			block[words] = val;
			if (++words == 16) {
				words = 0;
				Sha256Block.add(hash, block);
				return intEnable != 0;
			}
			break;
		}
		return false;
	}
}
