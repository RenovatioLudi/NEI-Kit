package gtnhqol.neikit.core;

import java.util.Set;

/**
 * One input of a craft step, for matching against what a machine already holds. Amounts are totals for all crafts:
 * items in pieces, fluids in mB.
 *
 * @param options ingredient ids that satisfy this input
 * @param requested total the step needs
 * @param shortfall part of it the player's stock does not cover
 * @param staged part of it that stock in the Preparation Area covers
 */
public record Demand(Set<String> options, long requested, long shortfall, long staged) {}
