package com.mejta.mejtamarket.logic;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

import com.mejta.mejtacore.api.MejtaCoreAPI;

/**
 * Listing fees and sales tax, in minor units. Both are percentages of a price, rounded half up, and both
 * leave the economy. Nobody ever gets less than nothing, and every result fits in a {@code long}.
 *
 * <p>Per-rank fee reductions resolve via {@code MejtaCoreAPI.permissions().getMinDouble}:
 * {@code mejtamarket.fees.sales_tax.<percent>} and {@code mejtamarket.fees.listing.<percent>}.
 */
public final class Fees {
	public static final String SALES_TAX_NODE = "mejtamarket.fees.sales_tax";
	public static final String LISTING_FEE_NODE = "mejtamarket.fees.listing";
	public static final double MAX_SALES_TAX_PERCENT = 50.0;
	public static final double MAX_LISTING_FEE_PERCENT = 25.0;

	private Fees() {
	}

	/** Resolves the active sales tax percentage for {@code seller} via rank permissions (lowest matching wins). */
	public static double salesTaxPercent(UUID seller, double defaultPercent) {
		double resolved = seller == null ? defaultPercent
				: MejtaCoreAPI.permissions().getMinDouble(seller, SALES_TAX_NODE, defaultPercent);
		return clampPercent(resolved, 0.0, MAX_SALES_TAX_PERCENT);
	}

	/** Resolves the active listing fee percentage for {@code seller} via rank permissions (lowest matching wins). */
	public static double listingFeePercent(UUID seller, double defaultPercent) {
		double resolved = seller == null ? defaultPercent
				: MejtaCoreAPI.permissions().getMinDouble(seller, LISTING_FEE_NODE, defaultPercent);
		return clampPercent(resolved, 0.0, MAX_LISTING_FEE_PERCENT);
	}

	public static double clampPercent(double percent, double min, double max) {
		if (!Double.isFinite(percent)) {
			return min;
		}
		return Math.max(min, Math.min(max, percent));
	}

	/** {@code percent} % of {@code amount}, rounded half up; {@code 0} for a zero or negative amount. */
	public static long percentOf(long amount, double percent) {
		if (amount <= 0 || percent <= 0) {
			return 0;
		}
		BigDecimal share = BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(percent)).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
		return Math.min(amount, share.longValue());
	}

	/** What the seller gets for a sale at {@code price}, after the sales tax. */
	public static long proceeds(long price, double taxPercent) {
		return Math.max(0, price - percentOf(price, taxPercent));
	}

	/** {@code unitPrice * count}, or {@code -1} if that does not fit in a {@code long}. */
	public static long total(long unitPrice, int count) {
		try {
			return Math.multiplyExact(unitPrice, (long) count);
		} catch (ArithmeticException e) {
			return -1;
		}
	}
}
