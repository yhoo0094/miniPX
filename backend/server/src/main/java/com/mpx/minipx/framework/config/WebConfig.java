package com.mpx.minipx.framework.config;

import org.springframework.core.env.Environment;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.mpx.minipx.framework.interceptor.ApiLoggingInterceptor;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final ApiLoggingInterceptor apiLoggingInterceptor;
    private final Environment environment;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        if (OpenAIConfig.isMacTest(environment)) {
            return;
        }
        registry.addInterceptor(apiLoggingInterceptor)
                .addPathPatterns("/**")             // 전체 API
                .excludePathPatterns(
                		"/api/item/getItemImage**"
                );
    }
}
