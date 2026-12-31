package app.lifepilot.adapters.mysql.goal;

import app.lifepilot.domain.goal.GoalSpec.Summary;
import app.lifepilot.ports.goal.GoalRepository;
import java.util.List;
import org.apache.ibatis.annotations.*;
import org.springframework.stereotype.Repository;

/** Only top-level tasks have goal_id. A child inherits the link through its parent. */
@Repository
class MySqlGoals implements GoalRepository {
    private final GoalMapper sql;

    MySqlGoals(GoalMapper sql) {
        this.sql = sql;
    }

    public List<Summary> list(Long before) {
        return sql.list(before);
    }

    public String title(long id) {
        return sql.title(id);
    }

    public long insert(String title) {
        if (sql.insert(title) != 1) throw new IllegalStateException();
        return sql.generated();
    }

    public void link(long stage, long goal) {
        if (sql.link(stage, goal) != 1) throw new IllegalStateException();
    }

    public boolean planned(long task) {
        return sql.planned(task);
    }
}

@Mapper
interface GoalMapper {
    @Select(
            """
        SELECT CAST(g.id AS CHAR) id,g.title,COALESCE(CAST(s.id AS CHAR),'') stage_id,
          COALESCE(s.title,'') stage,(SELECT COUNT(*) FROM task c WHERE c.parent_id=s.id) actions
        FROM goal g LEFT JOIN task s ON s.id=(SELECT MAX(t.id) FROM task t WHERE t.goal_id=g.id)
        WHERE g.archived_at IS NULL AND (#{before,jdbcType=BIGINT} IS NULL OR g.id < #{before,jdbcType=BIGINT})
        ORDER BY g.id DESC LIMIT 21
        """)
    List<Summary> list(@Param("before") Long before);

    @Select("SELECT title FROM goal WHERE id=#{id} AND archived_at IS NULL FOR UPDATE")
    String title(long id);

    @Insert("INSERT INTO goal(title) VALUES(#{title})")
    int insert(String title);

    @Select("SELECT LAST_INSERT_ID()")
    long generated();

    @Update("UPDATE task SET goal_id=#{goal} WHERE id=#{stage} AND parent_id IS NULL AND goal_id IS NULL")
    int link(@Param("stage") long stage, @Param("goal") long goal);

    @Select(
            "SELECT EXISTS(SELECT 1 FROM plan_item i JOIN daily_plan p ON p.id=i.plan_id WHERE p.is_current=1 AND i.task_id=#{task})")
    boolean planned(long task);
}
