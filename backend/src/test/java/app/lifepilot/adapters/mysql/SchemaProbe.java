package app.lifepilot.adapters.mysql;

@org.apache.ibatis.annotations.Mapper
public interface SchemaProbe {
    int version();
}
