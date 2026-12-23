package com.medbilling.core.billing;

import com.medbilling.core.money.Money;

/** A line's amounts: gross at MRP, discount, net (GST included), and the GST split. */
public record LineAmounts(Money gross, Money discount, Money net, Money taxable, Money cgst, Money sgst) {
}
