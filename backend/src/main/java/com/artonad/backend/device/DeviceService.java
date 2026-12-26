package com.artonad.backend.device;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DeviceService {

    private final DeviceRepository repository;

    public DeviceService(DeviceRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public DeviceResponse register(Long userId, DeviceRequest request) {

        Long id = repository.upsert(
                userId,
                request.token(),
                request.platform()
        );

        return new DeviceResponse(id);
    }

    @Transactional
    public void remove(Long deviceId, Long userId) {

        int deleted = repository.deleteOwned(deviceId, userId);

        if (deleted == 0) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Device not found"
            );
        }
    }
}