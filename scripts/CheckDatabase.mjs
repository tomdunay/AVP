import assert from "node:assert/strict"
import { readFileSync } from "node:fs"
import { DatabaseSync } from "node:sqlite"

const read = path => readFileSync(new URL("../" + path, import.meta.url), "utf8")
const schema = JSON.parse(read("app/schemas/com.avp.tv.data.db.AvpDatabase/2.json")).database
const kotlin = read("app/src/main/java/com/avp/tv/data/db/AvpDatabase.kt")
const db = new DatabaseSync(":memory:")
const create = name => schema.entities.find(t => t.tableName === name).createSql.replace("${TABLE_NAME}", name)
const query = method => {
  const matches = [...kotlin.matchAll(/@Query\("([^"]+)"\)\s+(?:suspend )?fun (\w+)\(/g)]
  return matches.find(m => m[2] === method && m[1].includes("watch_history"))[1]
}

// Reconstruct the v1 favorites table from the single-column v2 migration.
const favoriteTable = create("favorites")
const v1 = favoriteTable.replace(", `updatedAtMs` INTEGER NOT NULL DEFAULT 0", "")
assert.notEqual(v1, favoriteTable)
db.exec(v1)
db.exec("INSERT INTO favorites VALUES (1, 'Old favorite', 1, '/', 'movie', 'SMB', 0, 0, 100)")
const migration = kotlin.match(/db\.execSQL\("(ALTER TABLE favorites [^"]+)"\)/)[1]
db.exec(migration)
assert.equal(db.prepare("SELECT updatedAtMs FROM favorites WHERE alias = 'Old favorite'").get().updatedAtMs, 0)
db.exec(favoriteTable.replace("`favorites`", "expected_favorites"))
const info = table => db.prepare("PRAGMA table_info(" + table + ")").all()
assert.deepEqual(info("favorites"), info("expected_favorites"))

db.exec(create("watch_history"))
const insert = db.prepare("INSERT INTO watch_history VALUES (?, 'episode', 1, '/', 0, 60000, ?, 1)")
for (let i = 0; i < 1250; i++) insert.run("item" + i, i)
const recent = db.prepare(query("observeRecent")).all()
assert.equal(recent.length, 50)
assert.equal(recent[0].uri, "item1249")
assert.equal(db.prepare(query("getAll")).all().length, 1250)
const folder = db.prepare(query("observeFiles").replace(":uris", "?, ?")).all("item0", "item1000")
assert.equal(folder.length, 2)
assert.ok(folder.every(row => row.completed === 1))
db.close()
console.log("SQLite checks passed for the favorites migration, recent list, full history and folder status.")
