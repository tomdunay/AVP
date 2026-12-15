import {readFileSync, readdirSync} from "node:fs"
import {fileURLToPath} from "node:url"
import assert from "node:assert/strict"

process.chdir(fileURLToPath(new URL("../app/src/main", import.meta.url)))
const read = file => readFileSync(file, "utf8")
const expected = new Map()
for (const folder of readdirSync("res").filter(name => name.startsWith("values"))) {
    const xml = read("res/"+folder+"/strings.xml")
    for (const [,name,body] of xml.matchAll(/<string name="(\w+)"[^>]*>(.*?)<\/string>/gs)) {
        const required = Math.max(0, ...Array.from(body.matchAll(/%(\d+)\$[a-z]/gi), m => Number(m[1])))
        if (required) expected.set(name, Math.max(required, expected.get(name) || 0))
    }
}
let calls = 0
for (const file of readdirSync("java", {recursive:true}).filter(name=>name.endsWith(".kt"))) {
    const source = read("java/"+file).replace(/\/\*[\s\S]*?\*\//g, "")
    for (const match of source.matchAll(/\b(?:str|getString)\(\s*R\.string\.(\w+)\b/g)) {
        const required = expected.get(match[1])
        if (!required) continue
        let depth = 1, supplied = 0
        for (let i = match.index + match[0].length; i < source.length && depth; i++) {
            const ch = source[i]
            if (ch === '"') {
                while (++i < source.length && source[i] !== '"') if (source[i] === "\\") i++
            } else if ("([{".includes(ch)) depth++
            else if (")]}".includes(ch)) depth--
            else if (ch === "," && depth === 1) supplied++
        }
        assert(supplied >= required, file+" "+match[1]+": expected "+required+", received "+supplied)
        calls++
    }
}
console.log("Checked "+calls+" formatted string calls against localized placeholders.")
