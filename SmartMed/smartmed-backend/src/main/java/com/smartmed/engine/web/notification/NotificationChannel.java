package com.smartmed.engine.web.notification;

public interface NotificationChannel {
    String name();

    void deliver(NotificationDoc notification) throws Exception;
}
