package com.isp.notification.domain;

public enum NotificationStatus {
    PENDING,   // waiting to be sent (or to be retried)
    SENDING,   // taken by a sender; goes back to the queue if it is not finished in time
    SENT,
    FAILED     // gave up after the maximum number of attempts; can be retried by hand
}
