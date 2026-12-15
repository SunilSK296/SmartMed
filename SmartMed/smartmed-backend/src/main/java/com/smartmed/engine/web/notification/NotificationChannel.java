package com.smartmed.engine.web.notification;

/** A delivery channel (WebSocket push, log, e-mail...). Throwing signals a failed delivery to be retried. */
public interface NotificationChannel {

    String name();

    void deliver(NotificationDoc notification) throws Exception;
}
