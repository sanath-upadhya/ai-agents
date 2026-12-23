package com.example.shop;

import java.math.BigDecimal;

/** Where an order ships to, and the flat shipping fee for that region. */
public enum Region {
    DOMESTIC(new BigDecimal("5.99")),
    CANADA(new BigDecimal("12.50")),
    INTERNATIONAL(new BigDecimal("24.00"));

    private final BigDecimal flatFee;

    Region(BigDecimal flatFee) {
        this.flatFee = flatFee;
    }

    public BigDecimal flatFee() {
        return flatFee;
    }
}
