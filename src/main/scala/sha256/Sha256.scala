// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Peter Yates

package sha256

import spinal.core._
import spinal.lib._
import spinal.lib.bus.regif.{AccessType, SymbolName}

import hw.periph.{RegisterBus, RegisterDevice, RegisterPort}

/**
 * SHA-256's compression function (FIPS 180-4) as a peripheral on any
 * RegisterBus: 16 words in, 65 clock cycles, and the digest so far in eight
 * registers. The software pads the message.
 *
 * A message is a write of CONTROL.START, then its blocks into DATA, a word at a
 * time and each block's first word once BUSY is 0. The digest is DIGEST0 to
 * DIGEST7 when BUSY is 0 again. A word written while BUSY is 1 is lost and sets
 * OVERRUN. START abandons a block that is being hashed.
 *
 * It holds one message's state, so one message at a time.
 */
class Sha256[P <: Bundle with IMasterSlave](bus: RegisterBus[P])
    extends Component with RegisterDevice with RegisterPort[P] {
  import Sha256._

  val ioBus: P = slave(bus.port(WORDS))
  /** A pulse as a block is done, if INT_ENABLE.DONE. */
  val doneInterrupt = out Bool()

  val registers = bus.interface(ioBus, "Sha256")
  def registerWords: Int = WORDS

  val CONTROL = registers.newReg("What to do")
  CONTROL.field(Bool(), AccessType.W1P, "begin a message: the digest is SHA-256's initial value")(SymbolName("START"))
  // In the write's own cycle. The field's pulse is one later, with the message's
  // first word on a bus that writes in consecutive cycles.
  private val start = CONTROL.hitDoWrite && registers.writeData(0)
  val STATUS = registers.newReg("What the unit is doing")
  private val busyBit = STATUS.field(Bool(), AccessType.RO, "a block is being hashed")(SymbolName("BUSY"))
  private val overrun = STATUS.field(Bool(), AccessType.W1C, "a word was written while BUSY, and lost; write 1 to clear")(SymbolName("OVERRUN"))
  val INT_ENABLE = registers.newReg("What interrupts")
  private val doneEnable = INT_ENABLE.field(Bool(), AccessType.RW, "a block is done")(SymbolName("DONE"))
  val DATA = registers.newWrFifo("The message, a word at a time, first byte in the top bits; the 16th word starts the block")
  DATA.field(32, "four bytes")("WORD")

  private val hash = Vec(INITIAL.map(v => Reg(Bits(32 bits)) init (B(v, 32 bits))))
  for (i <- 0 until 8) {
    val r = registers.newRegAt((8 + i) * 4, s"Word $i of the digest")(SymbolName(s"DIGEST$i"))
    r.field(Bits(32 bits), AccessType.RO, "four bytes, the first in the top bits")(SymbolName("WORD")) := hash(i)
  }

  private val busy = Reg(Bool()) init (False)
  private val adding = Reg(Bool()) init (False)          // the block's last cycle
  private val round = Reg(UInt(6 bits)) init (0)
  private val words = Reg(UInt(4 bits)) init (0)         // of this block, so far
  private val w = Vec(Seq.fill(16)(Reg(UInt(32 bits))))  // the schedule's next 16 words
  private val v = Vec(Seq.fill(8)(Reg(UInt(32 bits))))   // a to h
  // h + K + W of the coming round, a cycle ahead: h is then g, and W is w(1).
  private val hkw = Reg(UInt(32 bits))
  private val k = Vec(K.map(U(_, 32 bits)))

  private def rotr(x: UInt, n: Int) = x.rotateRight(n)
  private val Seq(a, b, c, d, e, f, g, _) = v.toSeq
  private val t1 = hkw + (rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)) + ((e & f) ^ (~e & g))
  private val t2 = (rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)) + ((a & b) ^ (a & c) ^ (b & c))
  private val scheduled = (rotr(w(14), 17) ^ rotr(w(14), 19) ^ (w(14) |>> 10)) + w(9) +
    (rotr(w(1), 7) ^ rotr(w(1), 18) ^ (w(1) |>> 3)) + w(0)

  private def shiftIn(word: UInt): Unit = {
    for (i <- 0 until 15) w(i) := w(i + 1)
    w(15) := word
  }

  doneInterrupt := False
  busyBit := busy

  when(DATA.bus.valid && !busy) {
    shiftIn(DATA.bus.payload.asUInt)
    words := words + 1
    when(words === 15) {
      busy := True
      round := 0
      for (i <- 0 until 8) v(i) := hash(i).asUInt
      hkw := hash(7).asUInt + k(0) + w(1)
    }
  }
  when(busy && !adding) {
    shiftIn(scheduled)
    for (i <- 1 until 8 if i != 4) v(i) := v(i - 1)
    v(0) := t1 + t2
    v(4) := d + t1
    hkw := g + k(round + 1) + w(1)
    round := round + 1
    adding := round === 63
  }
  when(adding) {
    for (i <- 0 until 8) hash(i) := (hash(i).asUInt + v(i)).asBits
    adding := False
    busy := False
    doneInterrupt := doneEnable
  }
  // After the field's own write-one-to-clear: a loss in that cycle is kept.
  when(DATA.bus.valid && busy)(overrun := True)

  // Last, so that it wins over the block it abandons.
  when(start) {
    for (i <- 0 until 8) hash(i) := B(INITIAL(i), 32 bits)
    words := 0
    busy := False
    adding := False
    doneInterrupt := False
  }
}

object Sha256 {
  /** 16 words: four registers, room for four, and the digest. */
  val WORDS = 16

  private lazy val primes = Iterator.from(2).filter(n => (2 until n).forall(n % _ != 0)).take(64).toSeq
  /** The integer n-th root of x. */
  private def root(x: BigInt, n: Int): BigInt = {
    var (lo, hi) = (BigInt(0), BigInt(1) << (x.bitLength / n + 1))
    while (hi - lo > 1) { val m = (lo + hi) / 2; if (m.pow(n) <= x) lo = m else hi = m }
    lo
  }
  private val WORD = BigInt(1) << 32
  /** The first 32 bits of the fractions of the first eight primes' square
    * roots, and of the first 64's cube roots: the standard's definition. */
  val INITIAL: Seq[BigInt] = primes.take(8).map(p => root(BigInt(p) << 64, 2) % WORD)
  val K: Seq[BigInt] = primes.map(p => root(BigInt(p) << 96, 3) % WORD)
}
