package com.masil.chat.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.context.ApplicationEventPublisher;

/** 발행한 이벤트를 모아 두는 테스트용 발행기입니다. */
class RecordingEvents implements ApplicationEventPublisher {
    final List<Object> events = new ArrayList<>();

    @Override
    public void publishEvent(Object event) {
        events.add(event);
    }

    <T> List<T> of(Class<T> type) {
        return events.stream().filter(type::isInstance).map(type::cast).toList();
    }
}
