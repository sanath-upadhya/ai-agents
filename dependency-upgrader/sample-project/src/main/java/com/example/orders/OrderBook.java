package com.example.orders;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Multimaps;
import com.google.common.collect.ImmutableListMultimap;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Holds orders and answers simple questions about them. */
public final class OrderBook {

    private final List<Order> orders = new ArrayList<>();

    public void add(Order order) {
        orders.add(order);
    }

    public ImmutableList<Order> all() {
        return ImmutableList.copyOf(orders);
    }

    /** Orders grouped by desk, in the order they were booked. */
    public ImmutableListMultimap<String, Order> byDesk() {
        return Multimaps.index(orders, Order::desk);
    }

    /** Total quantity booked for one instrument. */
    public BigDecimal totalFor(String instrument) {
        return orders.stream()
                .filter(o -> o.instrument().equals(instrument))
                .map(Order::quantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
