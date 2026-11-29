package com.bank.internal.common.repository;

import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.Repository;

import java.util.Optional;

@NoRepositoryBean   // 부모 틀이라 이걸로는 객체를 만들지 않는다
public interface AppendOnlyRepository<T, ID> extends Repository<T,ID> {

    <S extends T> S save(S entity);

    Optional<T> findById(ID id);
}
