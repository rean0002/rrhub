package dk.rrhub.core.json;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.DeserializationConfig;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.deser.BeanDeserializerModifier;
import com.fasterxml.jackson.databind.deser.std.DelegatingDeserializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Enums i JSON skal stå præcis som deres navn. Jackson fjerner ellers selv mellemrum omkring navnet, så
 * {@code "HAVE "} blev til HAVE og {@code " g"} til en enhed. Det kan ikke slås fra med en indstilling, så alle enums
 * får her en tynd skal om Jacksons egen deserializer, der afviser tekst med mellemrum i enderne. Fejlen bliver til en
 * {@code InvalidFormatException} med feltets sti, og ApiExceptionHandler svarer 400 "Ugyldig værdi." ved feltet.
 *
 * <p>Tal og tal som tekst ({@code 1}, {@code "2"}) afvises af {@code fail-on-numbers-for-enums} i
 * application.properties. Spring Boot registrerer modulet i sin ObjectMapper, fordi det er en bean.
 */
@Component
public class StrictEnumModule extends SimpleModule {

    public StrictEnumModule() {
        super("StrictEnumModule");
        setDeserializerModifier(new BeanDeserializerModifier() {
            @Override
            public JsonDeserializer<?> modifyEnumDeserializer(DeserializationConfig config, JavaType type,
                                                              BeanDescription beanDesc,
                                                              JsonDeserializer<?> deserializer) {
                return new StrictEnumDeserializer(deserializer);
            }
        });
    }

    /** Sender alt videre til Jacksons enum-deserializer, men afviser først tekst med mellemrum i enderne. */
    static final class StrictEnumDeserializer extends DelegatingDeserializer {

        StrictEnumDeserializer(JsonDeserializer<?> delegate) {
            super(delegate);
        }

        @Override
        protected JsonDeserializer<?> newDelegatingInstance(JsonDeserializer<?> newDelegatee) {
            return new StrictEnumDeserializer(newDelegatee);
        }

        @Override
        public Object deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.hasToken(JsonToken.VALUE_STRING)) {
                String text = p.getText();
                if (!text.equals(text.strip())) {
                    return ctxt.handleWeirdStringValue(handledType(), text, "mellemrum omkring værdien");
                }
            }
            return super.deserialize(p, ctxt);
        }
    }
}
