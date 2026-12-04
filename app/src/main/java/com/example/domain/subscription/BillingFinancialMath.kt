package com.example.domain.subscription

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/**
 * Exact monetary representation using integer minor units (e.g., cents for USD, paise for INR,
 * whole yen for JPY) paired with an ISO-4217 currency code.
 * Never uses IEEE-754 Float or Double for currency arithmetic.
 */
data class MoneyMinorUnits(
    val amountMinor: Long,
    val currencyCode: String = DEFAULT_CURRENCY
) {
    val normalizedCurrency: String = currencyCode.trim().uppercase(Locale.US).ifBlank { DEFAULT_CURRENCY }

    val fractionDigits: Int
        get() = fractionDigitsFor(normalizedCurrency)

    operator fun plus(other: MoneyMinorUnits): MoneyMinorUnits {
        require(normalizedCurrency == other.normalizedCurrency) {
            "Currency mismatch: $normalizedCurrency vs ${other.normalizedCurrency}"
        }
        return MoneyMinorUnits(Math.addExact(amountMinor, other.amountMinor), normalizedCurrency)
    }

    operator fun minus(other: MoneyMinorUnits): MoneyMinorUnits {
        require(normalizedCurrency == other.normalizedCurrency) {
            "Currency mismatch: $normalizedCurrency vs ${other.normalizedCurrency}"
        }
        return MoneyMinorUnits(Math.subtractExact(amountMinor, other.amountMinor), normalizedCurrency)
    }

    fun coerceAtLeastZero(): MoneyMinorUnits =
        if (amountMinor < 0L) copy(amountMinor = 0L) else this

    fun toMajorBigDecimal(): BigDecimal =
        BigDecimal.valueOf(amountMinor).movePointLeft(fractionDigits)

    fun formatDisplay(locale: Locale = Locale.US): String {
        val decimals = fractionDigits
        val major = toMajorBigDecimal()
        return runCatching {
            val fmt = NumberFormat.getCurrencyInstance(locale)
            fmt.currency = Currency.getInstance(normalizedCurrency)
            fmt.minimumFractionDigits = decimals
            fmt.maximumFractionDigits = decimals
            fmt.format(major)
        }.getOrElse {
            if (decimals == 0) {
                "$normalizedCurrency $amountMinor"
            } else {
                "$normalizedCurrency ${major.setScale(decimals, RoundingMode.HALF_EVEN).toPlainString()}"
            }
        }
    }

    companion object {
        const val DEFAULT_CURRENCY = "USD"

        private val ZERO_DECIMAL_CURRENCIES = setOf(
            "BIF", "CLP", "DJF", "GNF", "JPY", "KMF", "KRW", "MGA",
            "PYG", "RWF", "UGX", "VND", "VUV", "XAF", "XOF", "XPF"
        )

        private val THREE_DECIMAL_CURRENCIES = setOf(
            "BHD", "IQD", "JOD", "KWD", "LYD", "OMR", "TND"
        )

        fun fractionDigitsFor(currencyCode: String): Int {
            val code = currencyCode.trim().uppercase(Locale.US)
            return when {
                code in ZERO_DECIMAL_CURRENCIES -> 0
                code in THREE_DECIMAL_CURRENCIES -> 3
                else -> runCatching { Currency.getInstance(code).defaultFractionDigits.coerceAtLeast(0) }
                    .getOrDefault(2)
            }
        }

        /**
         * Converts Google Play Billing's `priceAmountMicros` (millionths of major currency unit)
         * into exact integer minor units using BigDecimal banker's rounding.
         */
        fun fromMicros(priceAmountMicros: Long, currencyCode: String): MoneyMinorUnits {
            val normalized = currencyCode.trim().uppercase(Locale.US).ifBlank { DEFAULT_CURRENCY }
            val decimals = fractionDigitsFor(normalized)
            val divisor = BigDecimal.TEN.pow(6 - decimals)
            val minor = BigDecimal.valueOf(priceAmountMicros)
                .divide(divisor, 0, RoundingMode.HALF_EVEN)
                .longValueExact()
            return MoneyMinorUnits(minor, normalized)
        }

        fun zero(currencyCode: String = DEFAULT_CURRENCY): MoneyMinorUnits =
            MoneyMinorUnits(0L, currencyCode)
    }
}

data class TaxBreakdown(
    val subtotal: MoneyMinorUnits,
    val taxRateBasisPoints: Int,
    val taxAmount: MoneyMinorUnits,
    val total: MoneyMinorUnits
)

data class ProrationQuote(
    val fromTier: SubscriptionTier,
    val toTier: SubscriptionTier,
    val unusedCredit: MoneyMinorUnits,
    val targetPrice: MoneyMinorUnits,
    val netDueNow: MoneyMinorUnits,
    val remainingDays: Int,
    val totalPeriodDays: Int
)

/**
 * Deterministic financial math utilities for subscription tax/GST/VAT calculations and
 * mid-cycle plan upgrade proration using exact integer minor units and BigDecimal rounding.
 */
object BillingFinancialMath {

    private val TEN_THOUSAND = BigDecimal.valueOf(10_000L)

    /**
     * Computes exact tax breakdown using basis points (e.g., 1800 bps = 18.00% GST, 825 bps = 8.25% tax)
     * with banker's rounding ([RoundingMode.HALF_EVEN]) to prevent systematic bias.
     */
    fun calculateTax(
        subtotal: MoneyMinorUnits,
        taxRateBasisPoints: Int,
        roundingMode: RoundingMode = RoundingMode.HALF_EVEN
    ): TaxBreakdown {
        require(taxRateBasisPoints in 0..10_000) { "Tax rate basis points must be in 0..10000" }
        val taxMinor = BigDecimal.valueOf(subtotal.amountMinor)
            .multiply(BigDecimal.valueOf(taxRateBasisPoints.toLong()))
            .divide(TEN_THOUSAND, 0, roundingMode)
            .longValueExact()
        val tax = MoneyMinorUnits(taxMinor, subtotal.normalizedCurrency)
        return TaxBreakdown(
            subtotal = subtotal,
            taxRateBasisPoints = taxRateBasisPoints,
            taxAmount = tax,
            total = subtotal + tax
        )
    }

    /**
     * Calculates exact mid-cycle upgrade proration credit from [fromTier] to [toTier]
     * using remaining days in the current billing period.
     */
    fun calculateUpgradeProration(
        fromTier: SubscriptionTier,
        toTier: SubscriptionTier,
        fromPrice: MoneyMinorUnits = fromTier.defaultPrice,
        toPrice: MoneyMinorUnits = toTier.defaultPrice,
        remainingDays: Int,
        totalPeriodDays: Int
    ): ProrationQuote {
        require(totalPeriodDays > 0) { "totalPeriodDays must be positive" }
        require(fromPrice.normalizedCurrency == toPrice.normalizedCurrency) {
            "Proration requires matching currencies"
        }
        val clampedRemaining = remainingDays.coerceIn(0, totalPeriodDays)
        val creditMinor = if (fromTier.isPaidTier && !fromTier.isOneTime && clampedRemaining > 0) {
            BigDecimal.valueOf(fromPrice.amountMinor)
                .multiply(BigDecimal.valueOf(clampedRemaining.toLong()))
                .divide(BigDecimal.valueOf(totalPeriodDays.toLong()), 0, RoundingMode.HALF_EVEN)
                .longValueExact()
        } else {
            0L
        }
        val credit = MoneyMinorUnits(creditMinor, fromPrice.normalizedCurrency)
        val netDue = (toPrice - credit).coerceAtLeastZero()
        return ProrationQuote(
            fromTier = fromTier,
            toTier = toTier,
            unusedCredit = credit,
            targetPrice = toPrice,
            netDueNow = netDue,
            remainingDays = clampedRemaining,
            totalPeriodDays = totalPeriodDays
        )
    }
}
