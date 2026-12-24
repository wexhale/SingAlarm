package com.singalarm.system

import kotlin.random.Random

/**
 * 强制关闭闹钟使用的复杂两位数乘法题：
 * - 两因数均在 23..98（排除 10..22）
 * - 个位仅允许 {2, 3, 4, 6, 7, 8, 9}（彻底排除整十及尾 1、尾 5）
 * - 排除叠数（如 33、44）与两因数相等（如 37 × 37）
 * - 个位相乘必有进位（(a % 10) * (b % 10) >= 10）
 */
internal data class ForceCloseMathProblem(val a: Int, val b: Int) {
    val answer: Int get() = a * b
}

internal object ForceCloseMathChallenge {
    private val ALLOWED_ONES = setOf(2, 3, 4, 6, 7, 8, 9)

    internal fun isValidOperand(n: Int): Boolean {
        if (n !in 23..98) return false
        val tens = n / 10
        val ones = n % 10
        if (ones !in ALLOWED_ONES) return false
        if (tens == ones) return false
        return true
    }

    internal fun isValidPair(a: Int, b: Int): Boolean {
        if (!isValidOperand(a) || !isValidOperand(b)) return false
        if (a == b) return false
        if ((a % 10) * (b % 10) < 10) return false
        return true
    }

    internal val allProblems: List<ForceCloseMathProblem> by lazy {
        val operands = (23..98).filter(::isValidOperand)
        buildList {
            for (a in operands) {
                for (b in operands) {
                    if (isValidPair(a, b)) add(ForceCloseMathProblem(a, b))
                }
            }
        }
    }

    fun next(random: Random = Random.Default): ForceCloseMathProblem =
        allProblems[random.nextInt(allProblems.size)]
}
