package app.lifepilot.adapters.mysql.task;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** Named parameters bind the task SQL statements in TaskMapper.xml. */
@Mapper
interface TaskMapper {
    List<TaskRow> list(@Param("before") Long before, @Param("limit") int limit);

    TaskRow byKey(@Param("key") String key);

    TaskRow lock(@Param("id") long id);

    int insert(
            @Param("key") String key,
            @Param("title") String title,
            @Param("priority") Integer priority,
            @Param("due") LocalDateTime due,
            @Param("suggested") int suggested,
            @Param("at") LocalDateTime at);

    int attach(@Param("id") long id, @Param("parent") long parent);

    Long parent(@Param("id") long id);

    int edit(
            @Param("id") long id,
            @Param("title") String title,
            @Param("priority") Integer priority,
            @Param("due") LocalDateTime due,
            @Param("suggested") int suggested);

    int changeState(@Param("id") long id, @Param("from") String from, @Param("to") String to);

    int closeSession(@Param("id") long id, @Param("at") LocalDateTime at);

    int startSession(@Param("id") long id, @Param("at") LocalDateTime at);

    int recordOutcome(
            @Param("id") long id,
            @Param("decision") String decision,
            @Param("note") String note,
            @Param("at") LocalDateTime at);

    int withdraw(@Param("id") long id);
}
