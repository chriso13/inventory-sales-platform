package com.isp.common.contract;

import java.util.UUID;

/** Fixed id of the seeded administrator, shared by user-service (user row) and auth-service (credential). */
public final class BootstrapIds {
    private BootstrapIds() { }
    public static final UUID ADMIN_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    /** The branch every business starts with (seeded by branch-service; existing users and data are attached to it). */
    public static final UUID MAIN_BRANCH_ID = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
}
