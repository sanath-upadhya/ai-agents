package com.example.orders;

import com.google.common.base.Objects;

import java.math.BigDecimal;

/** One order in the book: an instrument, a quantity and the desk that booked it. */
public final class Order {

    private final String id;
    private final String instrument;
    private final BigDecimal quantity;
    private final String desk;

    public Order(String id, String instrument, BigDecimal quantity, String desk) {
        this.id = id;
        this.instrument = instrument;
        this.quantity = quantity;
        // Orders booked without a desk go to the default one.
        this.desk = Objects.firstNonNull(desk, "UNASSIGNED");
    }

    public String id() {
        return id;
    }

    public String instrument() {
        return instrument;
    }

    public BigDecimal quantity() {
        return quantity;
    }

    public String desk() {
        return desk;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Order other)) {
            return false;
        }
        return Objects.equal(id, other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    @Override
    public String toString() {
        return Objects.toStringHelper(this)
                .add("id", id)
                .add("instrument", instrument)
                .add("quantity", quantity)
                .add("desk", desk)
                .toString();
    }
}
