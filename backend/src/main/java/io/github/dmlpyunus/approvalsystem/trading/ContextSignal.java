package io.github.dmlpyunus.approvalsystem.trading;

import java.util.Map;

/**
 * One thing an approver should notice about an order, as a code the interface turns into words.
 *
 * @param code RATIO_HIGH, RATIO_USUAL, FIRST_ON_SYMBOL_SIDE, ABOVE_LARGEST or SPLIT_SUSPECT
 * @param tone warn or ok
 * @param values the numbers the words need, by name
 */
public record ContextSignal(String code, String tone, Map<String, Object> values) {
}
