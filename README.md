# jop-sha256

A SHA-256 accelerator for [JOP](https://github.com/peteryates1/jop-spinalhdl), kept as
a component in a repository of its own. It has the hardware, a Java library, a model
for JOP's simulator, and a design that uses it. No file of JOP's names it.

## Using it

With jop-spinalhdl checked out beside this:

```bash
cd ../jop-spinalhdl
ln -s ../../jop-sha256 components/sha256
make -C asm all                     # JOP's microcode, once in a checkout
make -C java JOP_PRESET=ep4cgx150Sha256 tools runtime
make -C java/apps/Small JOP_PRESET=ep4cgx150Sha256 APP_PKG=sha256 APP_NAME=Sha256Test
JOP_PRESET=ep4cgx150Sha256 .github/scripts/jopsim-differential.sh Small Sha256Test "SHA256 OK 10 checks"
make -C fpga/qmtech-ep4cgx150-sdram generate build program CFG=ep4cgx150Sha256
```

For another design, add the device to its preset:

```toml
[systems.devices.sha256]
type = "sha256.Sha256Type"
```

In Java:

```java
Sha256Digest d = new Sha256Digest();    // new Sha256Digest(false) hashes in software
d.update(bytes, 0, bytes.length);
int[] hash = new int[8];
d.digest(hash);
```

The accelerator holds one message's state, so one digest at a time may use it.

## What it does

It takes a block of 16 words and hashes it in 65 clock cycles. The software pads the
message. It interrupts at the end of a block, if asked. Its registers are described in
`Sha256.scala`, and JOP's build writes the Java driver and constants from them. The
hardware is written for any bus of jop-spinalhdl's `hardware` project;
`Sha256Type.scala` puts it on JOP's.

On a QMTECH EP4CGX150 (Cyclone IV GX) at 80 MHz, 2026-12-26, for 64 KB:

| | From words | From bytes |
|---|---|---|
| Accelerator | 3,355 KB/s | 545 KB/s |
| Software | 164 KB/s | 145 KB/s |

The unit is 1,775 logic elements, with no block RAM. From bytes, JOP spends its time
putting them into words.

## Tests

| Where | What |
|---|---|
| `sbt test` | the unit against Java's own SHA-256, on 151 lengths; START, lost words, the interrupt |
| `Sha256Test` | 10 checks through the library, the same in JopSim, on the RTL and on the board |

`sbt test` needs jop-spinalhdl beside this, with its microcode built (`make -C asm all`).

## Licence

GPL-3.0-or-later, as jop-spinalhdl is.
