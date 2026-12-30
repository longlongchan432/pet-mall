package com.petmall.mapper;

import com.petmall.entity.Announcement;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface AnnouncementMapper {

    /** 当前用户可见的有效公告（未过期、已发布、角色匹配），附带该用户的已读时间。 */
    List<Announcement> selectActive(@Param("role") Integer role, @Param("userId") Long userId);

    /** 管理端：全部公告（可按状态过滤）。 */
    List<Announcement> selectAll(@Param("status") Integer status);

    Announcement selectById(Long id);

    int insert(Announcement announcement);

    int updateStatus(@Param("id") Long id, @Param("status") Integer status);

    int delete(Long id);

    /** 标记已读（唯一键幂等）。 */
    int insertReadIgnore(@Param("announcementId") Long announcementId, @Param("userId") Long userId);

    int countUnread(@Param("role") Integer role, @Param("userId") Long userId);
}
