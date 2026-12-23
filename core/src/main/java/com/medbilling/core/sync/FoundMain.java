package com.medbilling.core.sync;

/** A main counter that answered on the shop network. */
public record FoundMain(String shopName, String address, int port) {
}
