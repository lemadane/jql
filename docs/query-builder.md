# Query builder and API reference

Every query-building method returns a new builder. Ignoring a return value leaves the original unchanged. Builders share no mutable condition/binding lists. Bound objects themselves should not be mutated after construction. Do not share mutable JDBC value objects across threads.

```java
var active = db.table("users").where("active", true);
var adults = active.where("age", ">=", 18);
var admins = active.where(group -> group.where("role", "admin").orWhere("role", "manager"));
```

Conditions are explicitly parenthesized as the chain grows and combine left-to-right. For `a OR (b AND c)`, use an explicit group. This differs from relying on SQL's implicit AND precedence. Groups return the final immutable ConditionBuilder from the lambda.

Supported predicate families include equality, comparisons, `whereNot`, `whereIn`/`whereNotIn`, `whereBetween`/`whereNotBetween`, NULL, LIKE, column comparisons, EXISTS subqueries, and raw clauses, with OR variants. Null equality becomes IS NULL; null inequality becomes IS NOT NULL. Empty IN is false; empty NOT IN is true. Null elements in an IN list retain SQL's three-valued semantics.

Identifiers support qualified names and explicit AS aliases. Invalid names/operators/sort directions are rejected. Use raw SQL deliberately when a function or expression is required:

```java
db.table("users").whereRaw("LOWER(email) = LOWER(?)", email).get();
db.query("SELECT COUNT(*) AS total FROM users WHERE active = ?", true).get(Long.class);
```

`select` accepts identifiers, aliases and wildcards, not function expressions. Arbitrary SELECT expressions and IN subqueries currently use `db.query`. Correlated EXISTS uses `whereColumn`. `with(name, query)` defines a CTE. `union` and `unionAll` snapshot their branch queries; branches must not have local ordering or pagination. Do not place a CTE inside a union branch; define it on the outer query.

Inner/left/right/full/cross joins are supported according to dialect capabilities. `join(table, lambda)` uses ConditionBuilder, with `whereColumn` for ON column comparisons and `where` for bound values. Alias selected columns to avoid ambiguous duplicate labels.

## Retrieval and modifications

| Method | Result / semantics |
| --- | --- |
| `get()`, `get(Class)`, `get(RowMapper)` | Eager immutable list; maps use JDBC labels |
| `first()`, `first(Class)`, `find(id[, Class])` | Optional row; default primary key `id` |
| `firstOrFail([Class])`, `findOrFail(id, Class)` | Row or RecordNotFoundException |
| `value(column[, Class])` | Optional scalar; missing row and SQL NULL both empty |
| `pluck(column[, Class])` | List, preserving SQL NULL entries |
| `count()` | Unpaginated row count, including distinct/grouped/union semantics |
| `sum`, `avg`, `min`, `max` | Optional; SQL NULL is empty; typed overloads available |
| `exists()`, `doesntExist()` | Boolean, with database EXISTS evaluation |
| `insert(object[, fields...])` | Affected rows; maps, records, field-based POJOs |
| `insert().set(...).execute()` | Fluent insert |
| `insertGetId(object, Class)` | Converted key, including UUID; configure `primaryKey(name)` |
| `insertBatch(collection)` | JDBC batch counts, atomic transaction; same column set required |
| `insertOrIgnore(object)` | Dialect-specific conflict handling |
| `upsert(object, conflictColumns, updateColumns)` | Explicit unique conflict target and update field list |
| `update(object[, fields...])`, `update().set(...).execute()` | Affected rows |
| `increment`, `decrement`, `delete` | Atomic SQL / affected rows |

SUM/AVG default to Optional<BigDecimal>; MIN/MAX default to Optional<Object>. Scalar aggregates reject grouped, distinct and union queries; use a raw aggregate query for those shapes. Aggregates ignore order/limit/offset.

Writes reject SELECT-only clauses rather than silently dropping them. Unfiltered UPDATE/DELETE require `allowAll()`. Empty condition groups, empty NOT IN, raw predicates, EXISTS and column comparisons cannot independently authorize writes. These guards prevent obvious accidents; they do not establish application authorization or prove a predicate excludes rows.

MySQL INSERT IGNORE can downgrade errors beyond uniqueness violations. MySQL upsert reacts to any unique key; its explicit conflict-column list cannot restrict which constraint triggers the update. PostgreSQL/SQLite use ON CONFLICT and INSERT RETURNING. MySQL generated keys use JDBC's generated-key result. Empty maps insert database defaults.

## Pagination and large results

`paginate(page, perPage[, Class])` is one-based and performs a count plus a page query. An empty result has lastPage 0. Two statements need an appropriate transaction/isolation level for snapshot consistency.

`simplePaginate(page, perPage, Class)` avoids the count by fetching one extra row. `cursorPaginate(size, after, Class)` orders by a unique, non-null primary key ascending; pass `nextCursor().orElseThrow()` to continue only when hasNext is true. The selected projection must include that key. Composite/reverse cursors are not implemented.

`chunk(size, Class, callback)` requires explicit deterministic ordering and no pre-existing pagination. Offset chunks can drift during concurrent modifications. `chunkById` handles deletion of prior rows without offset drift. Choose a genuinely unique key with `primaryKey`.

Streams are sequential and require try-with-resources. See the lifecycle and driver caveats in [virtual-threads.md](virtual-threads.md). Generated SQL is available through `toSql()` and immutable ordered `bindings()`; SQL inspection performs no JDBC work after initialization.
