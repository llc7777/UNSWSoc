package com.unswsoc.backend.renewal;

public enum RenewalStatus {
    PENDING_APPROVAL, APPROVED, DISPATCHING, OFFERED, ISSUED, REJECTED, FAILED, EXPIRED, UNCERTAIN;

    public boolean open() {
        return this == PENDING_APPROVAL || this == APPROVED || this == DISPATCHING || this == OFFERED || this == UNCERTAIN;
    }
}
