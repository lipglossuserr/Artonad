package com.artonad.backend.device;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class DeviceRepository {

    private final JdbcClient jdbc;

    public DeviceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Saves a device token for the user. If the same token already
     * exists, it is reassigned to this user and its time is refreshed.
     */
    public Long upsert(Long userId, String token, String platform) {

        return jdbc.sql("""
            INSERT INTO device_token (user_id, token, platform)
            VALUES (:userId, :token, :platform)
            ON CONFLICT (token) DO UPDATE
               SET user_id    = EXCLUDED.user_id,
                   platform   = EXCLUDED.platform,
                   updated_at = CURRENT_TIMESTAMP
            RETURNING device_id
            """)
            .param("userId", userId)
            .param("token", token)
            .param("platform", platform)
            .query(Long.class)
            .single();
    }

    /** Deletes the device only if it belongs to the user. */
    public int deleteOwned(Long deviceId, Long userId) {

        return jdbc.sql("""
            DELETE FROM device_token
            WHERE device_id = :deviceId
              AND user_id = :userId
            """)
            .param("deviceId", deviceId)
            .param("userId", userId)
            .update();
    }
}