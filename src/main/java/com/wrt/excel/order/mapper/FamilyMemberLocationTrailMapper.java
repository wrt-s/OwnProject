package com.wrt.excel.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wrt.excel.order.entity.FamilyMemberLocationTrail;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 家人位置足迹 Mapper
 */
@Mapper
public interface FamilyMemberLocationTrailMapper extends BaseMapper<FamilyMemberLocationTrail> {

    @Select("SELECT DISTINCT DATE(recorded_at) FROM family_member_location_trail "
            + "WHERE family_id = #{familyId} AND recorded_at >= #{since} "
            + "ORDER BY DATE(recorded_at) DESC")
    List<LocalDate> listDistinctDays(@Param("familyId") Long familyId,
                                     @Param("since") LocalDateTime since);

    @Select("SELECT DISTINCT DATE(recorded_at) FROM family_member_location_trail "
            + "WHERE family_id = #{familyId} AND user_id = #{userId} AND recorded_at >= #{since} "
            + "ORDER BY DATE(recorded_at) DESC")
    List<LocalDate> listDistinctDaysByUser(@Param("familyId") Long familyId,
                                           @Param("userId") Long userId,
                                           @Param("since") LocalDateTime since);
}
