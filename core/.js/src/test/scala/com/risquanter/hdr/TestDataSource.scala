/*
 * Copyright (C) 2025 Daniel Agota <danago@risquanter.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.risquanter.hdr

import scala.scalajs.js

/** Scala.js implementation: reads the reference data from disk via Node's
  * `fs` module (tests run in a Node jsEnv, which has no classpath resources).
  * The working directory of the Node process depends on how sbt was
  * launched, so a few candidate locations are probed.
  */
object TestDataSource:

  private val candidates = List(
    "core/src/test/resources/testfile.txt", // cwd = repo root (usual sbt launch)
    "../src/test/resources/testfile.txt",   // cwd = core/.js
    "src/test/resources/testfile.txt"       // cwd = core
  )

  def readTestFile(): String =
    val fs = js.Dynamic.global.require("fs")
    candidates.find(p => fs.existsSync(p).asInstanceOf[Boolean]) match
      case Some(path) => fs.readFileSync(path, "utf8").asInstanceOf[String]
      case None =>
        throw new AssertionError(
          s"Test file not found; tried: ${candidates.mkString(", ")} (cwd: ${js.Dynamic.global.process.cwd()})"
        )
