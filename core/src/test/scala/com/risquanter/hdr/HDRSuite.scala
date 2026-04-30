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

import scala.io.Source

/** Tests for HDR, ported from the Java HDRTest.
  *
  * Validates implementation against reference Excel calculations
  * using 10 000 data points.
  */
class HDRSuite extends munit.FunSuite:

  private val Separator    = ";"
  private val TestFile     = "testfile.txt"
  private val AbsTolHdr       = 0.000000000000001   // 1e-15 absolute
  private val RelTolLognormal  = 0.00000001          // 1e-8  relative (Acklam approx vs commons-math3)

  case class TestData(counter: Int, expectedHdr: Double, expectedLognormal: Double)

  private def readTestData(): List[TestData] =
    val stream = getClass.getClassLoader.getResourceAsStream(TestFile)
    assert(stream != null, s"Test file not found: $TestFile")
    val source = Source.fromInputStream(stream, "UTF-8")
    try
      source.getLines().zipWithIndex.map { (line, idx) =>
        val parts = line.split(Separator)
        assert(
          parts.length == 3,
          s"Malformed test data at line ${idx + 1}: expected 3 fields, got ${parts.length}"
        )
        TestData(
          parts(0).toInt,
          parts(1).toDouble,
          parts(2).toDouble
        )
      }.toList
    finally source.close()

  // ----------------------------------------------------------------
  //  Test 1: HDR output matches reference Excel implementation
  // ----------------------------------------------------------------
  test("HDR implementation matches Excel reference values") {
    val hdr = HDR(1, 2, 3, 4)
    val testData = readTestData()
    assertEquals(testData.size, 10000, "Expected 10 000 lines of test data")

    testData.foreach { td =>
      val actual = hdr.trial(td.counter.toLong)
      assertEqualsDouble(
        actual, td.expectedHdr, AbsTolHdr,
        s"HDR mismatch at counter ${td.counter}"
      )
    }

    // Verify Java/Scala modulo behaviour matches expected semantics
    assertEquals((-3) % 2, -1, "Scala % preserves dividend sign: (-3) % 2 == -1")
    assertEquals(HDR.mod(-3, 2), 1L, "HDR.mod(-3, 2) should equal 1")
  }

  // ----------------------------------------------------------------
  //  Test 2: HDR + LogNormal inverse CDF matches Excel reference
  //
  //  The original Java test used commons-math3 LogNormalDistribution.
  //  Here we use a pure-Scala approximation to keep the library
  //  cross-compilable. Relative tolerance 1e-8 accounts for Acklam
  //  approx divergence amplified by exp() in the distribution tails.
  // ----------------------------------------------------------------
  test("LogNormal generation matches Excel reference values") {
    val hdr = HDR(1, 2, 3, 4)
    val testData = readTestData()
    assertEquals(testData.size, 10000, "Expected 10 000 lines of test data")

    // LogNormal(mu=1, sigma=1) inverse CDF: exp(mu + sigma * Phi^{-1}(p))
    def lognormalInverseCdf(p: Double): Double =
      math.exp(1.0 + 1.0 * normalInverseCdf(p))

    testData.foreach { td =>
      val hdrValue = hdr.trial(td.counter.toLong)
      val actual   = lognormalInverseCdf(hdrValue)
      val relErr = if td.expectedLognormal == 0.0 then math.abs(actual)
                   else math.abs(actual - td.expectedLognormal) / math.abs(td.expectedLognormal)
      assert(
        relErr <= RelTolLognormal,
        f"Lognormal relative error at counter ${td.counter}: expected ${td.expectedLognormal}%.8f, got $actual%.8f (relErr=$relErr%.2e > $RelTolLognormal%.0e)"
      )
    }
  }

  // ----------------------------------------------------------------
  //  Test 3: MOD function behaviour (Excel-compatible)
  // ----------------------------------------------------------------
  test("MOD function behaviour") {
    assertEquals(HDR.mod(-3, 2), 1L, "MOD(-3, 2) should return 1")
    assertEquals(HDR.mod(4, 2),  0L, "MOD(4, 2) should return 0")
    assertEquals(HDR.mod(5, 2),  1L, "MOD(5, 2) should return 1")
    assertEquals(HDR.mod(-1, 2), 1L, "MOD(-1, 2) should return 1")
    assert(HDR.mod(-3, 2) > 0, "MOD with negative dividend should return positive result")
  }

  // ----------------------------------------------------------------
  //  Test 4: Basic HDR functionality
  // ----------------------------------------------------------------
  test("HDR basic functionality") {
    val hdr = HDR(1, 2, 3, 4)

    // Deterministic
    val v1 = hdr.trial(100)
    val v2 = hdr.trial(100)
    assertEquals(v1, v2, "HDR should be deterministic")

    // Different counters → different values
    val va = hdr.trial(1)
    val vb = hdr.trial(2)
    assertNotEquals(va, vb, "Different counters should produce different values")

    // Output in [0, 1)
    (1 to 1000).foreach { i =>
      val v = hdr.trial(i.toLong)
      assert(v >= 0.0 && v < 1.0, s"HDR output should be in [0,1), got $v")
    }
  }

  // -----------------------------------------------------------------
  //  Pure-Scala standard normal inverse CDF (Acklam's approximation)
  //  Precision: |error| < 1.15e-9 over the full range.
  // -----------------------------------------------------------------
  private def normalInverseCdf(p: Double): Double =
    // Coefficients for the rational approximation
    val a1 = -3.969683028665376e+01
    val a2 =  2.209460984245205e+02
    val a3 = -2.759285104469687e+02
    val a4 =  1.383577518672690e+02
    val a5 = -3.066479806614716e+01
    val a6 =  2.506628277459239e+00

    val b1 = -5.447609879822406e+01
    val b2 =  1.615858368580409e+02
    val b3 = -1.556989798598866e+02
    val b4 =  6.680131188771972e+01
    val b5 = -1.328068155288572e+01

    val c1 = -7.784894002430293e-03
    val c2 = -3.223964580411365e-01
    val c3 = -2.400758277161838e+00
    val c4 = -2.549732539343734e+00
    val c5 =  4.374664141464968e+00
    val c6 =  2.938163982698783e+00

    val d1 =  7.784695709041462e-03
    val d2 =  3.224671290700398e-01
    val d3 =  2.445134137142996e+00
    val d4 =  3.754408661907416e+00

    val pLow  = 0.02425
    val pHigh = 1.0 - pLow

    if p < pLow then
      // Lower tail
      val q = math.sqrt(-2.0 * math.log(p))
      (((((c1 * q + c2) * q + c3) * q + c4) * q + c5) * q + c6) /
        ((((d1 * q + d2) * q + d3) * q + d4) * q + 1.0)
    else if p <= pHigh then
      // Central region
      val q = p - 0.5
      val r = q * q
      (((((a1 * r + a2) * r + a3) * r + a4) * r + a5) * r + a6) * q /
        (((((b1 * r + b2) * r + b3) * r + b4) * r + b5) * r + 1.0)
    else
      // Upper tail
      val q = math.sqrt(-2.0 * math.log(1.0 - p))
      -(((((c1 * q + c2) * q + c3) * q + c4) * q + c5) * q + c6) /
        ((((d1 * q + d2) * q + d3) * q + d4) * q + 1.0)
