package com.petmall.mapper;

import com.petmall.entity.Notification;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface NotificationMapper {

    /** 幂等写入：唯一键冲突时返回 0（不抛异常），消费端据此判断"是否新通知"。 */
    int insertIgnore(Notification notification);

    List<Notification> selectPage(@Param("userId") Long userId,
                                  @Param("onlyUnread") boolean onlyUnread,
                                  @Param("offset") int offset,
                                  @Param("size") int size);

    int countByUser(@Param("userId") Long userId, @Param("onlyUnread") boolean onlyUnread);

    int countUnread(@Param("userId") Long userId);

    int markRead(@Param("userId") Long userId, @Param("id") Long id);

    int markAllRead(@Param("userId") Long userId);
}
