import {execFile} from 'node:child_process'
import {promisify} from 'node:util'
import {mkdirSync,writeFileSync,readFileSync} from 'node:fs'
mkdirSync('build/fleet',{recursive:true})
const apk='app/build/outputs/apk/'
for(const dir of ['debug','androidTest/debug']) if (!JSON.parse(readFileSync(apk+dir+'/output-metadata.json')).applicationId.startsWith('com.avp.tv.lab'))throw Error('Use -PavpLab')
const devices = process.argv.slice(2)
if (!devices.length || devices.some(id => !/^[A-Za-z0-9_.:-]+$/.test(id))) throw Error('Provide explicit adb serials')
await Promise.all(devices.map(async serial => {
    const ip = serial.replaceAll(':','_')
    const adb=async(...args)=>(await promisify(execFile)('adb',['-s',serial,...args],{maxBuffer:8000000,timeout:420000})).stdout
    try {
        for(const file of (process.env.TEST_ONLY ? ['androidTest/debug/app-debug-androidTest.apk'] : ['debug/app-debug.apk','androidTest/debug/app-debug-androidTest.apk'])){
            const result=await adb('install','-r',apk+file)
            if(!result.includes('Success'))throw Error(result)
        }
        console.log(ip,'installed')
        await adb('shell','input keyevent 224')
        const focus=await adb('shell','dumpsys window | grep mCurrentFocus')
        if(focus.includes('NotificationShade')) throw Error('locked')
        const report=await adb('shell','am instrument -w -r -e class com.avp.tv.PlaybackBench com.avp.tv.lab.test/androidx.test.runner.AndroidJUnitRunner')
        writeFileSync('build/fleet/'+ip+'-play.txt',report)
        console.log(ip, report.slice(-250))
        if(!report.includes('OK (1 test)')) throw Error('Playback failed')
    }catch(e){process.exitCode=1;console.error(ip,e.message.slice(0,300))}
}))
