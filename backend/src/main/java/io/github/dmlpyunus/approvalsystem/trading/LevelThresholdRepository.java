package io.github.dmlpyunus.approvalsystem.trading;

import org.springframework.data.repository.Repository;

import java.util.List;

interface LevelThresholdRepository extends Repository<LevelThreshold, Integer> {

	List<LevelThreshold> findAll();
}
