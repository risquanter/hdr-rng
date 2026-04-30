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

/** HDR (Hash-based Discrete Random) number generator.
  *
  * Based on: "Hash-based Discrete Random Number Generation for
  * Large-Scale Simulations", Proceedings of the 2019 Winter Simulation
  * Conference (WSC 2019).
  * Available at: https://www.informs-sim.org/wsc19papers/339.pdf
  *
  * This is a counter-based deterministic PRNG: the same five inputs
  * always yield the same `Double` in [0, 1). Different
  * `(counter, entityId, varId, seed3, seed4)` tuples produce
  * independent, uniformly distributed streams.
  *
  * @param entityId Entity identifier (e.g. company ID, project ID)
  * @param varId    Variable identifier (e.g. risk ID, cost category)
  * @param seed3    Additional seed for reproducibility (default 0)
  * @param seed4    Additional seed for reproducibility (default 0)
  */
final case class HDR(
    entityId: Long,
    varId: Long,
    seed3: Long = 0L,
    seed4: Long = 0L
):

  /** Generate a uniform random value for the given trial counter. */
  def trial(counter: Long): Double =
    HDR.generate(counter, entityId, varId, seed3, seed4)

object HDR:

  /** Generate a uniform random value in [0, 1).
    *
    * Pure function — the same inputs always produce the same output.
    * Constants are from WSC 2019, Table I (Hubbard).
    */
  inline def generate(
      counter: Long,
      entityId: Long,
      varId: Long,
      seed3: Long,
      seed4: Long
  ): Double =
    (mod(
      (mod(
        mod(
          999999999999989L,
          mod(
            counter * 2499997L + varId * 1800451L + entityId * 2000371L + seed3 * 1796777L + seed4 * 2299603L,
            7450589L
          ) * 4658L + 7450581L
        ) * 383L,
        99991L
      ) * 7440893L + mod(
        mod(
          999999999999989L,
          mod(
            counter * 2246527L + varId * 2399993L + entityId * 2100869L + seed3 * 1918303L + seed4 * 1624729L,
            7450987L
          ) * 7580L + 7560584L
        ) * 17669L,
        7440893L
      )) * 1343L,
      4294967296L
    ) + 0.5) / 4294967296.0

  /** Excel-compatible MOD: always returns a non-negative result.
    *
    * Java/Scala `%` preserves the sign of the dividend, whereas Excel's
    * `MOD(n, d)` always returns a value in [0, d). This implementation
    * matches the Excel semantics that the reference spreadsheet uses.
    *
    * {{{
    *   mod(-3, 2) == 1   // Java: (-3) % 2 == -1
    * }}}
    *
    * @throws ArithmeticException if `divisor` is zero
    */
  private[hdr] inline def mod(dividend: Long, divisor: Long): Long =
    ((dividend % divisor) + divisor) % divisor

  /** Create a curried generator bound to a specific entity/variable. */
  def createHdr(
      entityId: Long,
      varId: Long,
      seed3: Long = 0L,
      seed4: Long = 0L
  ): Long => Double =
    val hdr = HDR(entityId, varId, seed3, seed4)
    hdr.trial

  /** Create a generator function from seeds, taking (counter, entityId, varId). */
  def createGenerator(
      seed3: Long = 0L,
      seed4: Long = 0L
  ): (Long, Long, Long) => Double =
    (counter, entityId, varId) => generate(counter, entityId, varId, seed3, seed4)
