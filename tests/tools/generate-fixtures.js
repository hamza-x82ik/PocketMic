// Generates protocol/fixtures/frames.json independently of both implementations.
const fs=require("fs");
const frame=(t,p)=>{const b=Buffer.alloc(5+p.length);b.writeUInt32BE(p.length+1,0);b[4]=t;p.copy(b,5);return b};
const j=o=>Buffer.from(JSON.stringify(o),"utf8");
const audio=(seq,idx,n,f)=>{const b=Buffer.alloc(12+2*n);b.writeUInt32BE(seq,0);b.writeBigUInt64BE(BigInt(idx),4);for(let i=0;i<n;i++)b.writeInt16LE(f(i),12+2*i);return b};
const ramp=i=>((i*131)%65536)-32768;
const fx=[];const add=(name,type,payload,extra)=>{fx.push({name,type,hex:frame(type,payload).toString("hex"),...extra})};
add("hello",1,j({version:1,deviceId:"00000000-0000-4000-8000-000000000001",deviceName:"Téléphone",auth:{kind:"code",value:"123456"},codec:"pcm16",sampleRate:48000,channels:1,frameMs:10,muted:false}));
add("ready",2,j({version:1,receiverName:"Laptop",codec:"pcm16",sampleRate:48000,channels:1,frameMs:10,credential:"AAAA"}));
for(const [r,n] of [[48000,480],[44100,441],[16000,160]])add("audio_"+r,3,audio(1,n,n,ramp),{sequence:1,sampleIndex:n,samples:n});
add("audio_sequence_last",3,audio(0xffffffff,"2061584301600",480,()=>0),{sequence:4294967295,sampleIndex:2061584301600,samples:480});
add("audio_sequence_wrapped",3,audio(0,"2061584302080",480,()=>0),{sequence:0,sampleIndex:2061584302080,samples:480});
add("mute_on",4,j({muted:true}));add("mute_off",4,j({muted:false}));
add("stop",5,j({reason:"user"}));add("ping",6,j({id:7,reply:true}));
add("error",7,j({code:"auth_failed",message:"Wrong code",retry:false}));
const invalid=[{name:"zero_length",hex:"0000000003"},{name:"length_8193",hex:"0000200103"},{name:"length_huge",hex:"ffffffff03"}];
fs.writeFileSync(process.argv[2],JSON.stringify({note:"Audio samples in audio_<rate> fixtures are ((i*131) mod 65536) - 32768.",frames:fx,invalid},null,1)+"\n");
