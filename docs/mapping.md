# Mapping

Java records use their canonical constructor. All components are required, snake_case matches camelCase, and extra columns are ignored. POJOs use a no-argument constructor and nonstatic, nontransient fields, including inherited fields. Missing POJO fields retain constructor values. Setter-only JavaBeans and custom naming annotations are not yet supported.

Metadata is cached with ClassValue, allowing application classloaders to unload. Named Java modules must open mapped packages to reflection when their members are not publicly accessible.

Mapping uses JDBC column labels. Duplicate labels and normalized ambiguous property names fail clearly. SQL NULL cannot map to primitives. Integral conversions reject fractions and overflow; floating conversions reject infinity from overflow but retain ordinary floating-point rounding. Enum conversion uses exact constant names. UUID, BigDecimal, BigInteger, booleans, byte arrays, and common java.time types are supported where the driver returns compatible values.

Timezone-free values do not silently acquire a timezone. OffsetDateTime and Instant require explicit offset/instant-compatible values. JDBC Timestamp-to-Instant follows JDBC's timestamp representation. MySQL UUID keys must use textual values with the built-in mapping; BINARY(16) UUID conversion requires a custom mapper.

```java
var users = db.table("users").get(row -> new User(
        row.getUUID("id"),
        row.getString("first_name"),
        row.getString("last_name"),
        row.getString("email"),
        row.getLocalDateTime("created_at")
));
```

Rows are detached maps; custom mappers cannot retain a live ResultSet. Driver Blob/Clob/Array objects are not automatically materialized and are outside the current portable mapping contract. Select binary columns that the driver returns as byte arrays or supply application-specific low-level JDBC handling.
