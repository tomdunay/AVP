import {createHash} from "node:crypto"
import {execFileSync} from "node:child_process"
import {createReadStream, existsSync, readFileSync, readdirSync, mkdirSync, copyFileSync, writeFileSync, constants} from "node:fs"
import {resolve, join, basename} from "node:path"
import {fileURLToPath} from "node:url"
import assert from "node:assert/strict"

process.chdir(fileURLToPath(new URL("../", import.meta.url)))
const [command, previous, version, code] = process.argv.slice(2)
assert(["benchmark", "release", "verify"].includes(command),
    "Use benchmark [previous.apk], verify file.apk, or release - VERSION CODE")
const env = process.env
const sdk = env.ANDROID_HOME || env.ANDROID_SDK_ROOT ||
    (existsSync("local.properties") && readFileSync("local.properties", "utf8").match(/^sdk\.dir=(.+)$/m)?.[1].trim().replace(/\\([:\\ ])/g, "$1"))
assert(sdk, "Set ANDROID_HOME to the Android SDK")
const tools = join(sdk, "build-tools")
const signer = readdirSync(tools).sort((a,b)=>b.localeCompare(a,"en",{numeric:true}))
    .map(v=>join(tools,v,"lib","apksigner.jar")).find(existsSync)
assert(signer, "Install Android SDK build tools")
const java = env.JAVA_HOME ? join(env.JAVA_HOME, "bin", "java") : "java"
const jar = env.JAVA_HOME ? join(env.JAVA_HOME, "bin", "jar") : "jar"
function certificate(file) {
    const out = execFileSync(java, ["-jar", signer, "verify", "--print-certs", resolve(file)], {encoding:"utf8"})
    const digest = out.match(/certificate SHA-256 digest: (\w+)/)?.[1]
    assert(digest, "No signer found")
    return digest
}
async function verify(file, target, expected) {
    const cert = certificate(file)
    if (expected) assert.equal(cert, expected, "Signing identity changed")
    const files = execFileSync(jar, ["tf", file], {encoding:"utf8",maxBuffer:16*1024*1024}).split(/\r?\n/)
    const archs = [...new Set(files.filter(f=>/^lib\/[^/]+\/.*\.so$/.test(f)).map(f=>f.split("/")[1]))].sort()
    if (target) assert.deepEqual(archs, target === "universal" ? ["arm64-v8a","armeabi-v7a"] : [target])
    assert(archs.length)
    for (const abi of archs) for (const lib of ["libvlc.so","libvlcjni.so"]) assert(files.includes("lib/"+abi+"/"+lib))
    for (const required of ["AndroidManifest.xml","classes.dex"]) assert(files.includes(required))
    const hash = createHash("sha256")
    for await (const data of createReadStream(file)) hash.update(data)
    console.log(basename(file), archs.join(", "), "verified")
    return {cert, hash:hash.digest("hex")}
}
if (command === "verify") {
    console.log((await verify(previous)).hash)
} else {
    const production = command === "release"
    if (production) {
        assert(/^\d+\.\d+\.\d+$/.test(version) && /^[1-9]\d*$/.test(code), "Expected a version and positive integer code")
        for (const key of ["AVP_STORE_FILE","AVP_STORE_PASSWORD","AVP_KEY_ALIAS","AVP_KEY_PASSWORD"]) assert(env[key], "Missing " + key)
    }
    const build = production ? "release" : "benchmark"
    const task = production ? "assembleRelease" : "assembleBenchmark"
    const args = production ? ["-PavpVersionName="+version,"-PavpVersionCode="+code] : []
    const gradle = (...tasks)=>execFileSync(java,["-classpath","gradle/wrapper/gradle-wrapper.jar",
        "org.gradle.wrapper.GradleWrapperMain",...tasks,...args,"--max-workers=2","--console=plain"],{stdio:"inherit"})
    const directory = "app/build/outputs/apk/"+build
    let dest, signing = !production && previous ? certificate(previous) : null
    const sums = []
    if (production) gradle("testDebugUnitTest","lintDebug")
    // Finish on the universal build so the ordinary output remains usable.
    for (const abi of ["arm64-v8a","armeabi-v7a","universal"]) {
        if (abi === "universal") gradle(task)
        else gradle(task,"-PavpAbi="+abi)
        const meta = JSON.parse(readFileSync(join(directory,"output-metadata.json"),"utf8")).elements[0]
        const file = join(directory, meta.outputFile)
        const result = await verify(file,abi,signing)
        signing = result.cert
        if (!dest) {
            dest = join("dist","v"+meta.versionName+"-"+meta.versionCode)
            assert(!existsSync(dest),"Package directory already exists")
            mkdirSync(dest,{recursive:true})
        }
        const name = "AVP-v"+meta.versionName+"-"+abi+".apk"
        copyFileSync(file,join(dest,name),constants.COPYFILE_EXCL)
        sums.push(result.hash+"  "+name)
    }
    writeFileSync(join(dest,"SHA256SUMS"),sums.join("\n")+"\n",{flag:"wx"})
    console.log(dest)
}
