package com.mpx.minipx.framework.config;

import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.type.AnnotatedTypeMetadata;

@Configuration
public class OpenAIConfig {

    public static boolean isMacTest(Environment environment) {
        return environment.acceptsProfiles(Profiles.of("prod"))
                && "test".equalsIgnoreCase(environment.getProperty("mpx.mode", "").trim());
    }

    static class OpenAIAllowed implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return !isMacTest(context.getEnvironment());
        }
    }

    @Bean
    @Conditional(OpenAIAllowed.class)
    public OpenAIClient openAIClient(@Value("${openai.api-key}") String apiKey) {
        return OpenAIOkHttpClient.builder()
                .apiKey(apiKey)
                .build();
    }
}