//! Reserved local Spring Boot transport. No requests at startup.

#[cfg(test)]
mod tests {
    use serde_json::{json, Value};

    #[test]
    fn java_problem_projects_only_code_and_trace() -> Result<(), Box<dyn std::error::Error>> {
        let wire: Value =
            serde_json::from_str(include_str!("../../../../contracts/v1/transport.json"))?;
        let samples: Value =
            serde_json::from_str(include_str!("../../../../contracts/v1/examples.json"))?;
        let problem = &samples["javaProblem"];
        let status = problem["status"]
            .as_u64()
            .ok_or("missing status")?
            .to_string();
        assert_eq!(problem["code"], wire["java"]["errors"][status]);
        let projected = json!({
            "version": wire["version"],
            "requestId": samples["request"]["requestId"],
            "ok": false,
            "error": {"code": problem["code"], "traceId": problem["traceId"]},
        });
        assert_eq!(projected, samples["failure"]);
        assert_eq!(
            samples["scalars"]["id"]
                .as_str()
                .ok_or("missing id")?
                .parse::<i64>()?,
            i64::MAX
        );
        Ok(())
    }
}
