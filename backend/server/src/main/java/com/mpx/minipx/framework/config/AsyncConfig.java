package com.mpx.minipx.framework.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

// @Async 메소드를 별도 스레드에서 실행한다(주문 알림 등)
@Configuration
@EnableAsync
public class AsyncConfig {
}
