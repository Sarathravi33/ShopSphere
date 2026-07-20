package com.shopsphere.bulkimportservice.ingest;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StagedProductRowRepository extends JpaRepository<StagedProductRow, Long> {
    List<StagedProductRow> findAllByOrderByIdDesc(Pageable pageable);
}
