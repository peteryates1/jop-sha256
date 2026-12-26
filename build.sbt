// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Peter Yates

// A SHA-256 accelerator for JOP, as a component of its own: jop-spinalhdl's
// commands build it into a design from a link in its components/ folder. This
// build is for the component's own tests, and takes jop-spinalhdl as source from
// the checkout beside this one. Its microcode must be built (make -C asm all).
lazy val jop = ProjectRef(file("../jop-spinalhdl"), "root")

lazy val sha256 = (project in file("."))
  .dependsOn(jop)
  .settings(
    name := "jop-sha256",
    scalaVersion := "2.13.18",
    libraryDependencies ++= Seq(
      compilerPlugin("com.github.spinalhdl" %% "spinalhdl-idsl-plugin" % "1.12.2"),
      "org.scalatest" %% "scalatest" % "3.2.17" % Test),
    scalacOptions ++= Seq("-deprecation", "-feature", "-unchecked", "-language:reflectiveCalls"),
    fork := true,
    javaOptions += "-Xss16M",
    Test / parallelExecution := false
  )
