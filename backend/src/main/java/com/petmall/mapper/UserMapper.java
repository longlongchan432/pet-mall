package com.petmall.mapper;

import com.petmall.entity.User;
import org.apache.ibatis.annotations.Param;
import java.util.List;

public interface UserMapper {
    User selectById(Long id);
    User selectByUsername(String username);
    User selectByEmail(String email);
    User selectByPhone(String phone);
    List<User> selectAll(@Param("role") Integer role, @Param("status") Integer status);
    /** 分页版：role/status 过滤 + SQL LIMIT。 */
    List<User> selectPage(@Param("role") Integer role, @Param("status") Integer status,
                          @Param("offset") Integer offset, @Param("pageSize") Integer pageSize);
    int countPage(@Param("role") Integer role, @Param("status") Integer status);
    int insert(User user);
    int update(User user);
    int updatePassword(@Param("id") Long id, @Param("password") String password);
    int updateStatus(@Param("id") Long id, @Param("status") Integer status);
    int updateBalance(@Param("id") Long id, @Param("amount") java.math.BigDecimal amount);
    /**
     * 条件扣款：余额不足时返回 0，不会把余额扣成负数。
     * 先查余额再无条件扣减在并发下会超扣（两个请求同时通过校验），必须由 DB 兜底。
     */
    int deductBalance(@Param("id") Long id, @Param("amount") java.math.BigDecimal amount);
    long countUsers(@Param("role") Integer role);
}

