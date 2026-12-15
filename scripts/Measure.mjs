import assert from "node:assert/strict"
import {execFileSync} from "node:child_process"
import {mkdirSync, writeFileSync} from "node:fs"
import {createInterface} from "node:readline/promises"
import {setTimeout as wait} from "node:timers/promises"
import {fileURLToPath} from "node:url"

const serial = process.argv[2], runs = Number(process.argv[3] ?? 5)
assert(serial && Number.isInteger(runs) && runs >= 1 && runs <= 20, "Expected DEVICE_SERIAL and optional run count (1-20)")
const pkg = "com.avp.tv"
const device = (...args) => execFileSync("adb", ["-s",serial,"shell",...args],{encoding:"utf8",maxBuffer:8*1024*1024})
const folder = fileURLToPath(new URL("../build/measurements/"+Date.now()+"/", import.meta.url))
mkdirSync(folder,{recursive:true})
function save(name, value) { writeFileSync(folder + name, value) }
save("device.txt",device("getprop","ro.product.model") + device("getprop","ro.build.version.release"))
const samples = []
for (let i=0;i<runs;i++) {
    const raw = device("am","start","-S","-W","-n",pkg+"/.MainActivity")
    save("launch-"+i+".txt",raw)
    const match = raw.match(/TotalTime:\s*(\d+)/)
    assert(match,"No launch timing found in " + raw)
    samples.push(Number(match[1]))
    await wait(3000)
}
samples.sort((a,b)=>a-b)
const median = (samples[Math.floor((runs-1)/2)] + samples[Math.floor(runs/2)])/2
save("startup.json",JSON.stringify({samplesMs:samples,medianMs:median,worstMs:samples.at(-1)},null,2))
save("memory-before.txt",device("dumpsys","meminfo",pkg))
device("dumpsys","gfxinfo",pkg,"reset")
const rl = createInterface({input:process.stdin,output:process.stdout})
try {
    await rl.question("Navigate a large folder and IPTV list for 30 seconds. Press Enter to capture frame statistics. ")
    save("frames.txt",device("dumpsys","gfxinfo",pkg,"framestats"))
    await rl.question("Open and close the player 20 times, then press Enter to capture memory use. ")
    save("memory-after.txt",device("dumpsys","meminfo",pkg))
} finally {
    rl.close()
}
console.log(folder)
