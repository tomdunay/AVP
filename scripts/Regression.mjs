import {execFile, spawn} from "node:child_process"
import {promisify} from "node:util"
import {readFileSync, mkdirSync, writeFileSync} from "node:fs"
import {createServer} from "node:http"
import assert from "node:assert/strict"

const [mode, ...devices] = process.argv.slice(2)
assert(devices.length && ["install","smoke","stream","live","uhd","cycles"].includes(mode))
const base = "app/build/outputs/apk/"
const dir = "build/fleet/"
mkdirSync(dir,{recursive:true})
const server = createServer((req,res) => {
    if (req.url !== "/clip.ts") return res.writeHead(404).end()
    res.writeHead(200, {"Content-Type":"video/mp2t"})
    const child = spawn("ffmpeg",["-nostdin","-loglevel","error","-re","-stream_loop","-1","-i",
        "app/build/fixtures/30.mp4","-c","copy","-f","mpegts","pipe:1"],{windowsHide:true})
    child.stdout.pipe(res)
    res.on("close",()=>child.kill())
    child.on("error",()=>res.destroy())
})
if(mode==="stream") await new Promise(resolve=>server.listen(18653,"127.0.0.1",resolve))
await Promise.all(devices.map(async id=>{
    assert(/^[a-zA-Z0-9_.:-]+$/.test(id))
    const adb = async (...args) => (await promisify(execFile)("adb",["-s",id,...args],{timeout:1800000})).stdout
    const shell = cmd => adb("shell",cmd)
    let reversed=false
    try {
        if(mode==="install"){
            for(const [folder,pkg] of [["debug","com.avp.tv.lab"],["androidTest/debug","com.avp.tv.lab.test"]]){
                const path=base+folder+"/"
                const meta=JSON.parse(readFileSync(path+"output-metadata.json"))
                assert.equal(meta.applicationId,pkg)
                assert.match(await adb("install","-r",path+meta.elements[0].outputFile),/Success/)
            }
            console.log(id,"installed")
            return
        }
        await shell("input keyevent 224")
        let args=""
        if(mode==="stream"){
            await adb("reverse","--no-rebind","tcp:18653","tcp:18653")
            reversed=true
            args="-e cycles 1 -e seconds 240 -e clip http://127.0.0.1:18653/clip.ts"
        }
        if(mode==="live"){
            const feeds = {
                dw:"https://amg01644-amg01644c1-amgplt0343.playout.now3.amagi.tv/ts-eu-w1-n2/playlist/amg01644-amg01644c1-amgplt0343/playlist.m3u8",
                aje:"https://live-hls-apps-aje-fa.getaj.net/AJE/index.m3u8"
            }
            const url = feeds[process.env.AVP_FEED || "dw"]
            assert.equal(typeof url,"string")
            args="-e cycles 1 -e seconds 300 -e clip "+url
        }
        if(mode==="uhd") args="-e cycles 3 -e uhd true"
        const cls=mode==="smoke"?"AvpDeviceTest":"PlaybackBench"
        const output=await shell("am instrument -w -r "+args+" -e class com.avp.tv."+cls+" com.avp.tv.lab.test/androidx.test.runner.AndroidJUnitRunner")
        writeFileSync(dir+id.replaceAll(":","_")+"-"+mode+"-"+Date.now()+".txt",output)
        console.log(id,mode,output.slice(-125))
        if(!output.includes("OK (")) process.exitCode=1
    } catch(e) {console.error(id,e.message);process.exitCode=1}
    finally {if(reversed) await adb("reverse","--remove","tcp:18653")}
}))
server.close()
