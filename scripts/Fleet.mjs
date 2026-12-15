import {execFile} from 'node:child_process'
import {promisify} from 'node:util'
import {mkdirSync,writeFileSync} from 'node:fs'
mkdirSync('build/fleet',{recursive:true})
const wait=ms=>new Promise(r=>setTimeout(r,ms))
const devices = process.argv.slice(3)
if (!devices.length || devices.some(id => !/^[A-Za-z0-9_.:-]+$/.test(id))) throw Error('Provide explicit adb serials')
if (!/^[\w-]+$/.test(process.argv[2])) throw Error('Invalid run label')
await Promise.all(devices.map(async serial => {
    const ip = serial.replaceAll(':','_')
    const adb=async(...args)=>(await promisify(execFile)('adb',['-s',serial,...args],{maxBuffer:8000000,timeout:300000})).stdout
    const sh=(...a)=>adb('shell',...a)
    const pkg='com.avp.tv'
    const save=(name,data)=>writeFileSync('build/fleet/'+ip+'-'+process.argv[2]+'-'+name+'.txt',data)
    try {
        await sh('input','keyevent','224')
        await wait(1200)
        if(process.argv[2].startsWith('compiled')) console.log(ip,await sh('cmd package compile -m speed -f com.avp.tv'))
        let times=[]
        for(let i=0;i<5;i++){
            const start=Date.now(); const raw=await sh('am','start','-S','-W','-n',pkg+'/.MainActivity')
            const value=Number(raw.match(/TotalTime:\s*(\d+)/)?.[1])
            if (value > Date.now()-start+500 || !value) {times.push(null)} else times.push(value)
            await wait(2200)
        }
        const front=async()=> (await sh('dumpsys window | grep mCurrentFocus')).includes(pkg+'/')
        if(!await front())throw Error('not foreground '+times)
        const mem=async()=> (await sh('dumpsys meminfo '+pkg)).split('\n').filter(l=>l.includes('TOTAL')||l.includes('Native Heap')).join('\n')
        const before=await mem()
        await sh('dumpsys','gfxinfo',pkg,'reset')
        await sh('for n in 1 2 3 4 5 6; do input keyevent 20 20 20 20 20 19 19 19 19 19; done')
        await wait(900)
        const gfx=await sh('dumpsys','gfxinfo',pkg,'framestats')
        save('frames',gfx)
        const report={times,before,after:await mem(),front:await front(),frames:gfx.split('\n').filter(l=>/Total frames|Janky frames|percentile/.test(l)).slice(0,6)}
        save('startup',JSON.stringify(report))
        console.log(ip,times,report.frames)
    }catch(e){process.exitCode=1;console.error(ip,e.message.slice(0,200))}
}))
