package dev.kairo.runtime.introspection;

import dev.kairo.state.State;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

final class AotModelMetadataProviderTest {

    private static final class SyntheticAotModel {
        @SuppressWarnings("unused")
        public final State<String> customField = State.of("aot-value");
    }

    @AfterEach
    void resetProvider() {
        UIModelIntrospector.registerProvider(ModelMetadataProvider.REFLECTION_FALLBACK);
    }

    @Test
    void allowsCustomModelMetadataProviderToInterceptIntrospectionWithoutReflection() {
        ModelMetadata syntheticMeta = new ModelMetadata(
                SyntheticAotModel.class,
                Object.class,
                Map.of("customField", new PropertyMetadata(
                        "customField",
                        String.class,
                        String.class,
                        true,
                        true,
                        true,
                        false,
                        false,
                        target -> "intercepted",
                        null
                )),
                Map.of(),
                Map.of(),
                Map.of(),
                java.util.List.of()
        );

        ModelMetadataProvider customProvider = targetClass -> {
            if (targetClass == SyntheticAotModel.class) {
                return Optional.of(syntheticMeta);
            }
            return Optional.empty();
        };

        UIModelIntrospector.registerProvider(customProvider);

        ModelMetadata resolved = UIModelIntrospector.introspect(SyntheticAotModel.class);
        assertThat(resolved).isSameAs(syntheticMeta);
        assertThat(resolved.properties()).containsKey("customField");
        assertThat(resolved.properties().get("customField").getter().apply(new SyntheticAotModel()))
                .isEqualTo("intercepted");
    }
}
