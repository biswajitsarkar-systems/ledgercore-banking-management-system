package io.github.biswajitsarkarsystems.ledgercore.common.money;

import java.math.BigDecimal;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public class StrictStringMoneyDeserializer extends ValueDeserializer<BigDecimal> {

    @Override
    public BigDecimal deserialize(JsonParser parser, DeserializationContext ctxt) {
        if (parser.currentToken() != JsonToken.VALUE_STRING) {
            return ctxt.reportInputMismatch(
                    BigDecimal.class,
                    "Monetary value must be provided as a JSON string (e.g., \"100.0000\").");
        }
        String raw = parser.getValueAsString();
        try {
            return MoneyUtils.parseStrictNonNegative(raw);
        } catch (IllegalArgumentException ex) {
            return ctxt.reportInputMismatch(BigDecimal.class, "%s", ex.getMessage());
        }
    }
}