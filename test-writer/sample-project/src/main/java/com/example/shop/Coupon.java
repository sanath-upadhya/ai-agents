package com.example.shop;

import java.math.BigDecimal;

/**
 * A discount code.
 *
 * @param code         what the customer types, for example "SAVE10"
 * @param percentOff   the discount, from 1 to 100
 * @param minimumSpend the subtotal the order must reach for the coupon to apply
 */
public record Coupon(String code, int percentOff, BigDecimal minimumSpend) {

    public Coupon {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("code must not be blank");
        }
        if (percentOff < 1 || percentOff > 100) {
            throw new IllegalArgumentException("percentOff must be between 1 and 100");
        }
        if (minimumSpend == null || minimumSpend.signum() < 0) {
            throw new IllegalArgumentException("minimumSpend must be zero or more");
        }
    }
}
