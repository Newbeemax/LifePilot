package app.lifepilot.adapters.mysql.plan;

import java.time.*;
import java.util.*;
import org.apache.ibatis.annotations.*;

/** Keep UTC storage separate from the local date that names a plan. */
@Mapper
interface PlanMapper {
    record StoredItem(long taskId, LocalDateTime startAt, LocalDateTime endAt, boolean estimated) {}

    @Select("SELECT revision FROM daily_plan WHERE current_day=#{day}")
    Long revision(@Param("day") LocalDate day);

    @Select(
            """
        SELECT i.task_id,i.start_at,i.end_at,i.estimated FROM plan_item i
        JOIN daily_plan p ON p.id=i.plan_id WHERE p.current_day=#{day} ORDER BY i.position_no
        """)
    List<StoredItem> items(@Param("day") LocalDate day);

    @Select(
            """
        <script>SELECT id FROM task WHERE state NOT IN ('completed','cancelled') AND id IN
        <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach> FOR UPDATE</script>
        """)
    Set<Long> schedulable(@Param("ids") Set<Long> ids);

    @Update("UPDATE daily_plan SET is_current=0 WHERE current_day=#{day} AND revision=#{revision}")
    int retire(@Param("day") LocalDate day, @Param("revision") long revision);

    @Insert("INSERT INTO daily_plan(local_day,revision,is_current) VALUES(#{day},#{revision},1)")
    int insert(@Param("day") LocalDate day, @Param("revision") long revision);

    @Select("SELECT id FROM daily_plan WHERE current_day=#{day}")
    long planId(@Param("day") LocalDate day);

    @Insert(
            """
        INSERT INTO plan_item(plan_id,task_id,position_no,start_at,end_at,estimated)
        VALUES(#{planId},#{item.taskId},#{position},#{item.startAt,jdbcType=TIMESTAMP},
          #{item.endAt,jdbcType=TIMESTAMP},#{item.estimated})
        """)
    int add(@Param("planId") long planId, @Param("position") int position, @Param("item") StoredItem item);
}
