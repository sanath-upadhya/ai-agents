package com.example.shop;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Works out what a customer pays for an order: subtotal, coupon discount and shipping.
 *
 * All amounts are in dollars and every result is rounded to cents (half up).
 */
public class PriceCalculator {

    /** Domestic orders at or above this subtotal ship free. */
    public static final BigDecimal FREE_SHIPPING_THRESHOLD = new BigDecimal("50.00");

    /**
     * Adds up the lines of an order.
     *
     * @return the sum of every line's total, rounded to cents; 0.00 for an empty order
     * @throws IllegalArgumentException if {@code items} is null
     */
    public BigDecimal subtotal(List<LineItem> items) {
        if (items == null) {
            throw new IllegalArgumentException("items must not be null");
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (LineItem item : items) {
            sum = sum.add(item.total());
        }
        return cents(sum);
    }

    /**
     * Takes a coupon's discount off a subtotal.
     *
     * The coupon applies only when the subtotal is at least its minimum spend. A null
     * coupon means no discount. The result is never below zero.
     *
     * @return the subtotal after the discount, rounded to cents
     */
    public BigDecimal applyCoupon(BigDecimal subtotal, Coupon coupon) {
        if (coupon == null || subtotal.compareTo(coupon.minimumSpend()) < 0) {
            return cents(subtotal);
        }
        BigDecimal discount = subtotal
                .multiply(BigDecimal.valueOf(coupon.percentOff()))
                .divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
        return cents(subtotal.subtract(discount).max(BigDecimal.ZERO));
    }

    /**
     * The shipping fee for an order.
     *
     * Domestic orders whose subtotal is at or above {@link #FREE_SHIPPING_THRESHOLD}
     * ship free. Every other order pays its region's flat fee.
     *
     * @param subtotal the order's subtotal before any coupon
     */
    public BigDecimal shippingFee(BigDecimal subtotal, Region region) {
        if (region == Region.DOMESTIC && subtotal.compareTo(FREE_SHIPPING_THRESHOLD) > 0) {
            return cents(BigDecimal.ZERO);
        }
        return cents(region.flatFee());
    }

    /**
     * What the customer pays: the subtotal after the coupon, plus shipping (worked out on
     * the subtotal before the coupon).
     */
    public BigDecimal orderTotal(List<LineItem> items, Coupon coupon, Region region) {
        BigDecimal subtotal = subtotal(items);
        return cents(applyCoupon(subtotal, coupon).add(shippingFee(subtotal, region)));
    }

    private static BigDecimal cents(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}
