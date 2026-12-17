package com.medbilling.core.billing;

import com.medbilling.core.money.Money;

/** Taxable value and GST for all lines at one GST rate. */
public record GstSlab(int gstBasisPoints, Money taxable, Money cgst, Money sgst) {
}
