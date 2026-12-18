package com.fintech.platform.notification.domain.model;

public enum NotificationChannel {

    EMAIL,
    SMS,
    PUSH,
    /** Persisted in the database and pushed over WebSocket when a session is connected. */
    IN_APP
}
