// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Peter Yates

package sha256

import java.security.MessageDigest

import org.scalatest.funsuite.AnyFunSuite
import spinal.core.sim._

/** The accelerator against Java's own SHA-256, on JOP's I/O bus. */
class Sha256Test extends AnyFunSuite {
  private val (control, status, intEnable, data, digest) = (0, 1, 2, 3, 8)
  private val (busy, overrun) = (1, 2)

  private lazy val compiled = SimConfig.workspacePath("build/sim").compile(Sha256Device())

  private class Bench(dut: Sha256Device) {
    var interrupts = 0
    SimTimeout(20000000)
    dut.clockDomain.forkStimulus(10)
    dut.ioBus.rd #= false; dut.ioBus.wr #= false; dut.ioBus.addr #= 0; dut.ioBus.wrData #= 0
    dut.clockDomain.onSamplings(if (dut.doneInterrupt.toBoolean) interrupts += 1)
    dut.clockDomain.waitSampling(5)

    def read(a: Int): Long = {
      sleep(2); dut.ioBus.addr #= a; dut.ioBus.rd #= true
      sleep(1); val v = dut.ioBus.rdData.toLong
      dut.clockDomain.waitSampling(); sleep(2); dut.ioBus.rd #= false
      v
    }
    def write(a: Int, v: Long): Unit = {
      sleep(2); dut.ioBus.addr #= a; dut.ioBus.wrData #= v; dut.ioBus.wr #= true
      dut.clockDomain.waitSampling(); sleep(2); dut.ioBus.wr #= false
    }
    def idle(): Unit = while ((read(status) & busy) != 0) {}
    def block(words: Seq[Long]): Unit = { idle(); words.foreach(write(data, _)) }
    def result(): String = { idle(); (0 until 8).map(i => f"${read(digest + i)}%08x").mkString }
    def hash(message: Array[Byte]): String = { write(control, 1); blocks(message).foreach(block); result() }
  }

  /** The message padded, as blocks of 16 words. */
  private def blocks(m: Array[Byte]): Seq[Seq[Long]] = {
    val zeros = (119 - m.length % 64) % 64
    val bytes = m ++ Array(0x80.toByte) ++ Array.fill(zeros)(0.toByte) ++ java.nio.ByteBuffer.allocate(8).putLong(m.length * 8L).array
    bytes.grouped(4).map(_.foldLeft(0L)((w, b) => w << 8 | (b & 0xff))).toSeq.grouped(16).toSeq
  }
  private def expected(m: Array[Byte]): String =
    MessageDigest.getInstance("SHA-256").digest(m).map(b => f"${b & 0xff}%02x").mkString

  private def sim(name: String)(body: (Sha256Device, Bench) => Unit): Unit =
    test(name)(compiled.doSim(name.replaceAll("\\W+", "_"), seed = 1)(dut => body(dut, new Bench(dut))))

  test("the constants are the standard's") {
    assert(Sha256.INITIAL.head == BigInt("6a09e667", 16) && Sha256.INITIAL.last == BigInt("5be0cd19", 16))
    assert(Sha256.K.head == BigInt("428a2f98", 16) && Sha256.K.last == BigInt("c67178f2", 16) && Sha256.K.size == 64)
  }

  sim("the standard's own examples") { (_, b) =>
    assert(b.hash("abc".getBytes) == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    assert(b.hash("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".getBytes) ==
      "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1")
  }

  sim("every length across three blocks, and random bytes, as Java hashes them") { (_, b) =>
    val r = new scala.util.Random(1)
    for (n <- 0 to 150) {
      val m = new Array[Byte](n); r.nextBytes(m)
      assert(b.hash(m) == expected(m), s"$n bytes")
    }
  }

  sim("a block takes 65 cycles") { (dut, b) =>
    b.write(control, 1)
    b.write(intEnable, 1)
    blocks(Array()).head.foreach(b.write(data, _))
    var cycles = 0
    while (b.interrupts == 0) { dut.clockDomain.waitSampling(); cycles += 1 }
    assert(cycles == 65)
  }

  sim("a word written while busy is lost, and said to be") { (_, b) =>
    val m = "abc".getBytes
    b.write(control, 1)
    b.block(blocks(m).head)
    b.write(data, 0x12345678L)
    assert((b.read(status) & (busy | overrun)) == (busy | overrun))
    assert(b.result() == expected(m))
    assert(b.read(status) == overrun)
    b.write(status, overrun)
    assert(b.read(status) == 0)
    // The lost word is not the next block's first.
    assert(b.hash(m) == expected(m))
  }

  sim("START abandons a block, wherever it is") { (dut, b) =>
    val m = "abc".getBytes
    b.write(intEnable, 1)
    // Part of one, then every cycle of one being hashed.
    b.write(control, 1); b.write(data, 1); b.write(data, 2)
    assert(b.hash(m) == expected(m))
    val before = b.interrupts
    for (n <- 0 to 62) {
      b.write(control, 1); b.block(Seq.fill(16)(0xffffffffL))
      dut.clockDomain.waitSampling(n)
      b.write(control, 1)
      assert(b.read(status) == 0, s"after $n cycles")
      assert(b.read(digest) == 0x6a09e667L, s"after $n cycles")
    }
    assert(b.interrupts == before, "an abandoned block interrupted")
    assert(b.hash(m) == expected(m))
  }

  sim("a word right after START is the message's first") { (_, b) =>
    val m = "abc".getBytes
    b.write(control, 1); b.block(Seq.fill(16)(1L)); b.idle()
    b.write(data, 0xffffffffL)
    b.write(control, 1)
    blocks(m).head.foreach(b.write(data, _))
    assert(b.result() == expected(m))
  }

  sim("a block's end interrupts once if enabled, and not otherwise") { (dut, b) =>
    b.hash(new Array[Byte](100))
    assert(b.interrupts == 0)
    b.write(intEnable, 1)
    b.hash(new Array[Byte](100))
    dut.clockDomain.waitSampling(5)
    assert(b.interrupts == 2)
  }
}
