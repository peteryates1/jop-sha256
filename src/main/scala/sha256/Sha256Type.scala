// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Peter Yates

package sha256

import spinal.core._

import jop.config.RegIfDeviceType
import jop.io.{JopRegisterBus, RegIfDevice}

/** The accelerator on JOP's I/O bus. */
case class Sha256Device() extends Sha256(JopRegisterBus) with RegIfDevice {
  override def busInterrupts: Seq[Bool] = Seq(doneInterrupt)
}

/** What a preset names: `type = "sha256.Sha256Type"`. */
object Sha256Type extends RegIfDeviceType {
  val key = "sha256"
  val device = "Sha256"
  val addrBits: Int = log2Up(Sha256.WORDS)
  val interruptCount = 1
  def component(p: Map[String, Any]) = Sha256Device()
  override def simModel(p: Map[String, Any]) = Some("new sha256.Sha256Sim()")
}
