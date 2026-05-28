package com.mall.points.common.util;

import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
public class SqlIndexAdvisor {

    private static final Pattern WHERE_PATTERN = Pattern.compile(
            "WHERE\\s+(.+?)(?:GROUP\\s+BY|ORDER\\s+BY|LIMIT|$)",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern JOIN_PATTERN = Pattern.compile(
            "JOIN\\s+(\\w+)\\s+ON\\s+(.+?)(?:WHERE|GROUP|ORDER|LIMIT|$)",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern ORDER_BY_PATTERN = Pattern.compile(
            "ORDER\\s+BY\\s+(.+?)(?:LIMIT|$)",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern GROUP_BY_PATTERN = Pattern.compile(
            "GROUP\\s+BY\\s+(.+?)(?:ORDER|HAVING|LIMIT|$)",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern COLUMN_PATTERN = Pattern.compile(
            "(\\w+)\\s*(=|>|<|>=|<=|!=|<>|IN|LIKE|BETWEEN)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern TABLE_PATTERN = Pattern.compile(
            "FROM\\s+(\\w+)",
            Pattern.CASE_INSENSITIVE);

    public List<IndexSuggestion> analyze(String sql, long executionTimeMs, long scannedRows) {
        List<IndexSuggestion> suggestions = new ArrayList<>();

        if (executionTimeMs > 1000 || scannedRows > 10000) {
            log.warn("检测到慢查询: 执行时间={}ms, 扫描行数={}", executionTimeMs, scannedRows);
        }

        String tableName = extractTableName(sql);
        if (tableName == null) {
            return suggestions;
        }

        Set<String> whereColumns = extractWhereColumns(sql);
        Set<String> joinColumns = extractJoinColumns(sql);
        Set<String> orderColumns = extractOrderByColumns(sql);
        Set<String> groupColumns = extractGroupByColumns(sql);

        Map<String, Integer> columnFrequency = new HashMap<>();
        for (String col : whereColumns) columnFrequency.merge(col, 3, Integer::sum);
        for (String col : joinColumns) columnFrequency.merge(col, 5, Integer::sum);
        for (String col : orderColumns) columnFrequency.merge(col, 2, Integer::sum);
        for (String col : groupColumns) columnFrequency.merge(col, 4, Integer::sum);

        if (!whereColumns.isEmpty() && scannedRows > 1000) {
            String[] sortedColumns = columnFrequency.entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                    .limit(3)
                    .map(Map.Entry::getKey)
                    .toArray(String[]::new);

            if (sortedColumns.length > 0) {
                IndexSuggestion suggestion = IndexSuggestion.builder()
                        .tableName(tableName)
                        .indexName("idx_" + tableName + "_" + String.join("_", sortedColumns))
                        .columns(Arrays.asList(sortedColumns))
                        .indexType("COMPOSITE")
                        .reason(buildReason(whereColumns, joinColumns, orderColumns, groupColumns, scannedRows))
                        .expectedBenefit(calculateBenefit(scannedRows, executionTimeMs))
                        .build();
                suggestions.add(suggestion);
            }
        }

        if (!joinColumns.isEmpty()) {
            for (String col : joinColumns) {
                if (!whereColumns.contains(col)) {
                    IndexSuggestion suggestion = IndexSuggestion.builder()
                            .tableName(tableName)
                            .indexName("idx_" + tableName + "_" + col)
                            .columns(Collections.singletonList(col))
                            .indexType("SINGLE")
                            .reason("JOIN 关联字段缺少索引: " + col)
                            .expectedBenefit(50)
                            .build();
                    suggestions.add(suggestion);
                }
            }
        }

        if (!orderColumns.isEmpty() && scannedRows > 5000) {
            IndexSuggestion suggestion = IndexSuggestion.builder()
                    .tableName(tableName)
                    .indexName("idx_" + tableName + "_order_" + String.join("_", orderColumns))
                    .columns(new ArrayList<>(orderColumns))
                    .indexType("ORDER")
                    .reason("ORDER BY 字段缺少索引，导致 filesort: " + String.join(", ", orderColumns))
                    .expectedBenefit(calculateBenefit(scannedRows, executionTimeMs) / 2)
                    .build();
            suggestions.add(suggestion);
        }

        if (!groupColumns.isEmpty() && scannedRows > 5000) {
            IndexSuggestion suggestion = IndexSuggestion.builder()
                    .tableName(tableName)
                    .indexName("idx_" + tableName + "_group_" + String.join("_", groupColumns))
                    .columns(new ArrayList<>(groupColumns))
                    .indexType("GROUP")
                    .reason("GROUP BY 字段缺少索引，导致临时表: " + String.join(", ", groupColumns))
                    .expectedBenefit(calculateBenefit(scannedRows, executionTimeMs) / 2)
                    .build();
            suggestions.add(suggestion);
        }

        return suggestions;
    }

    public String generateCreateIndexSql(IndexSuggestion suggestion) {
        StringBuilder sb = new StringBuilder();
        sb.append("CREATE INDEX ");
        sb.append(suggestion.getIndexName());
        sb.append(" ON ");
        sb.append(suggestion.getTableName());
        sb.append(" (");
        sb.append(String.join(", ", suggestion.getColumns()));
        sb.append(");");
        return sb.toString();
    }

    public String generateDropIndexSql(IndexSuggestion suggestion) {
        return "DROP INDEX " + suggestion.getIndexName() + " ON " + suggestion.getTableName() + ";";
    }

    private String extractTableName(String sql) {
        Matcher matcher = TABLE_PATTERN.matcher(sql);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    private Set<String> extractWhereColumns(String sql) {
        Set<String> columns = new LinkedHashSet<>();
        Matcher matcher = WHERE_PATTERN.matcher(sql);
        while (matcher.find()) {
            String whereClause = matcher.group(1);
            Matcher colMatcher = COLUMN_PATTERN.matcher(whereClause);
            while (colMatcher.find()) {
                String col = colMatcher.group(1).toLowerCase();
                if (!isSqlKeyword(col)) {
                    columns.add(col);
                }
            }
        }
        return columns;
    }

    private Set<String> extractJoinColumns(String sql) {
        Set<String> columns = new LinkedHashSet<>();
        Matcher matcher = JOIN_PATTERN.matcher(sql);
        while (matcher.find()) {
            String onClause = matcher.group(2);
            Matcher colMatcher = Pattern.compile("(\\w+)\\s*=").matcher(onClause);
            while (colMatcher.find()) {
                String col = colMatcher.group(1).toLowerCase();
                if (!isSqlKeyword(col)) {
                    columns.add(col);
                }
            }
        }
        return columns;
    }

    private Set<String> extractOrderByColumns(String sql) {
        Set<String> columns = new LinkedHashSet<>();
        Matcher matcher = ORDER_BY_PATTERN.matcher(sql);
        while (matcher.find()) {
            String orderClause = matcher.group(1).trim();
            for (String part : orderClause.split(",")) {
                String col = part.trim().split("\\s+")[0].toLowerCase();
                if (!isSqlKeyword(col) && !col.isEmpty()) {
                    columns.add(col);
                }
            }
        }
        return columns;
    }

    private Set<String> extractGroupByColumns(String sql) {
        Set<String> columns = new LinkedHashSet<>();
        Matcher matcher = GROUP_BY_PATTERN.matcher(sql);
        while (matcher.find()) {
            String groupClause = matcher.group(1).trim();
            for (String part : groupClause.split(",")) {
                String col = part.trim().toLowerCase();
                if (!isSqlKeyword(col) && !col.isEmpty()) {
                    columns.add(col);
                }
            }
        }
        return columns;
    }

    private boolean isSqlKeyword(String word) {
        Set<String> keywords = new HashSet<>(Arrays.asList(
                "and", "or", "not", "is", "null", "true", "false",
                "in", "like", "between", "exists", "as", "on", "where",
                "having", "by", "order", "group", "limit", "offset",
                "asc", "desc", "nulls", "first", "last"
        ));
        return keywords.contains(word.toLowerCase());
    }

    private String buildReason(Set<String> whereCols, Set<String> joinCols,
                               Set<String> orderCols, Set<String> groupCols,
                               long scannedRows) {
        StringBuilder sb = new StringBuilder();
        sb.append("扫描行数=").append(scannedRows).append(", ");
        if (!whereCols.isEmpty()) sb.append("WHERE字段=").append(whereCols).append(", ");
        if (!joinCols.isEmpty()) sb.append("JOIN字段=").append(joinCols).append(", ");
        if (!orderCols.isEmpty()) sb.append("ORDER字段=").append(orderCols).append(", ");
        if (!groupCols.isEmpty()) sb.append("GROUP字段=").append(groupCols);
        return sb.toString();
    }

    private int calculateBenefit(long scannedRows, long executionTimeMs) {
        double rowFactor = Math.log10(Math.max(scannedRows, 10)) * 10;
        double timeFactor = executionTimeMs / 100.0;
        return (int) Math.min(95, rowFactor + timeFactor);
    }

    @Data
    @Builder
    public static class IndexSuggestion {
        private String tableName;
        private String indexName;
        private List<String> columns;
        private String indexType;
        private String reason;
        private int expectedBenefit;
    }
}
