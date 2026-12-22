package com.famcura.repository;

import com.famcura.entity.PushSubscription;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PushSubscriptionRepository extends JpaRepository<PushSubscription, Long> {

    List<PushSubscription> findAllByUserIdAndEnabledTrue(Long userId);

    List<PushSubscription> findAllByUserId(Long userId);

    Optional<PushSubscription> findByEndpointHashAndUserId(String endpointHash, Long userId);

    Optional<PushSubscription> findByEndpointHash(String endpointHash);
}
