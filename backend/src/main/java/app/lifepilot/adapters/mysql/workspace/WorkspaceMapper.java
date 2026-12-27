package app.lifepilot.adapters.mysql.workspace;

import java.time.LocalDate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface WorkspaceMapper {
    WorkspaceRow lockOwned(@Param("subject") byte[] subject);

    int insertProfile(@Param("subject") byte[] subject, @Param("zone") String zone);

    boolean hasExistingData();

    int claimDay(@Param("subject") byte[] subject, @Param("day") LocalDate day);
}
