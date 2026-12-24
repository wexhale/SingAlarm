package com.singalarm.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ForceCloseMathChallengeTest {

    @Test
    fun rejectsSimpleOrTrivialPairs() {
        val rejected = listOf(
            10 to 20,
            30 to 40,
            40 to 35,
            40 to 56,
            12 to 34,
            21 to 43,
            25 to 36,
            22 to 47,
            33 to 78,
            47 to 47,
            23 to 42, // 个位 3*2 = 6 < 10 无进位
            32 to 43  // 个位 2*3 = 6 < 10 无进位
        )
        rejected.forEach { (a, b) ->
            assertFalse("不应允许 $a × $b", ForceCloseMathChallenge.isValidPair(a, b))
        }
    }

    @Test
    fun acceptsComplexPairs() {
        val accepted = listOf(
            37 to 68,
            83 to 79,
            24 to 38,
            49 to 73,
            98 to 87
        )
        accepted.forEach { (a, b) ->
            assertTrue("应当允许 $a × $b", ForceCloseMathChallenge.isValidPair(a, b))
        }
    }

    @Test
    fun allGeneratedProblemsSatisfyEveryConstraint() {
        val pool = ForceCloseMathChallenge.allProblems
        assertTrue("题库应足够丰富，实际=${pool.size}", pool.size >= 1500)
        val forbiddenOnes = setOf(0, 1, 5)
        for (p in pool) {
            assertTrue("${p.a} 应 >= 23", p.a in 23..98)
            assertTrue("${p.b} 应 >= 23", p.b in 23..98)
            assertFalse("${p.a} 个位不能为 0/1/5", (p.a % 10) in forbiddenOnes)
            assertFalse("${p.b} 个位不能为 0/1/5", (p.b % 10) in forbiddenOnes)
            assertTrue("${p.a} 不能为叠数", p.a / 10 != p.a % 10)
            assertTrue("${p.b} 不能为叠数", p.b / 10 != p.b % 10)
            assertTrue("${p.a} 与 ${p.b} 不能相等", p.a != p.b)
            assertTrue("${p.a} × ${p.b} 个位相乘须有进位", (p.a % 10) * (p.b % 10) >= 10)
            assertEquals(p.a * p.b, p.answer)
        }
    }

    @Test
    fun randomSamplingAlwaysProducesValidComplexProblems() {
        val random = Random(20261224)
        repeat(500) {
            val p = ForceCloseMathChallenge.next(random)
            assertTrue("随机抽题必须合法: ${p.a} × ${p.b}", ForceCloseMathChallenge.isValidPair(p.a, p.b))
        }
    }
}
