package com.fundaro.zodiac.taurus.domain.convocation;

import com.fundaro.zodiac.taurus.domain.convocation.ConvocationRuleType;

/** One criterion: the instrument of an {@code INSTRUMENT} rule, the person of the other two. */
public record ConvocationRule(ConvocationRuleType type, Long instrumentId, Long userId) {
    public static ConvocationRule instrument(Long instrumentId) {
        return new ConvocationRule(ConvocationRuleType.INSTRUMENT, instrumentId, null);
    }

    public static ConvocationRule user(Long userId) {
        return new ConvocationRule(ConvocationRuleType.USER, null, userId);
    }

    public static ConvocationRule excluded(Long userId) {
        return new ConvocationRule(ConvocationRuleType.EXCLUDED_USER, null, userId);
    }
}
