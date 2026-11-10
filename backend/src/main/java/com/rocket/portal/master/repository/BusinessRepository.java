package com.rocket.portal.master.repository;

import com.rocket.portal.master.entity.Business;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BusinessRepository extends JpaRepository<Business, Long> {

    // TODO(확인 필요): business.name 에 유니크 인덱스가 없다. 같은 이름이 둘이면 ID 가 작은 것을 쓴다
    Optional<Business> findFirstByNameOrderById(String name);
}
