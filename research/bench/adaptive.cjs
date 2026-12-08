'use strict';
// Offline analysis only. Restricted model: one fixed aim per block, full unit boxes,
// all station targets, no respawns. No game input or camera control.
const sub=(a,b)=>a.map((x,i)=>x-b[i]),offset=(a,h)=>[a[0]+.5,a[1]+h,a[2]+.5];
const unit=a=>{let n=Math.hypot(...a);return a.map(x=>x/n)};
const angle=(a,b)=>Math.acos(Math.min(1,Math.max(-1,a[0]*b[0]+a[1]*b[1]+a[2]*b[2])))*180/Math.PI;
function entry(e,d,p){
 let lo=0,hi=Infinity;
 for(let k=0;k<3;k++){
  let x=p[k]-e[k],v=d[k];
  if(Math.abs(v)<1e-12){if(x>=-1e-9||x+1<=1e-9)return Infinity;continue}
  let a=x/v,b=(x+1)/v;if(a>b)[a,b]=[b,a];
  lo=Math.max(lo,a);hi=Math.min(hi,b);
  if(hi-lo<=1e-9)return Infinity;
 }
 return lo;
}
// Simulated live observations. No Minecraft APIs, input control or automation.
let seed=174319;
function rnd(){seed=(Math.imul(seed,1664525)+1013904223)>>>0;return seed/4294967296}
function heading(){const y=2*rnd()-1,t=rnd()*Math.PI*2,r=Math.sqrt(1-y*y);return [r*Math.cos(t),y,r*Math.sin(t)]}
function graph(items,eye,start,exit){
 const n=items.length,S=n,T=n+1,ids=items.map((_,i)=>i);
 const rays=items.map(x=>sub(x[1],eye)),dirs=[...rays,start,sub(exit,eye)].map(unit);
 const D=dirs.map(a=>Float64Array.from(dirs,b=>angle(a,b)));
 const pre=ids.map(()=>[]),post=ids.map(()=>[]),reach=new Set();
 for(const i of ids){
  const t=entry(eye,rays[i],items[i][0]);
  if(t*Math.hypot(...rays[i])>4.4999)continue;
  reach.add(i);
  for(const j of ids)if(i!==j&&entry(eye,rays[i],items[j][0])<t-1e-8){pre[i].push(j);post[j].push(i)}
 }
 return {n,S,T,ids,D,pre,post,reach};
}
function closure(g,absent){
 const live=new Set(g.ids.filter(i=>!absent.has(i))),out=[];
 for(;;){
  const i=g.ids.find(j=>live.has(j)&&g.reach.has(j)&&g.pre[j].every(v=>!live.has(v)));
  if(i===undefined)return out;
  live.delete(i);out.push(i);
 }
}
function solve(g,remaining,head,lock,rank,mode,tail=null){
 const {n,S,T,D,pre,post}=g;
 const members=new Set(remaining);const first=lock===null?[]:[lock];
 if(lock!==null){if(!members.has(lock)||pre[lock].some(x=>members.has(x)))throw Error('bad lock');members.delete(lock)}
 const ids=[...members],origin=lock??head;
 const ready=ids.filter(i=>pre[i].every(v=>!members.has(v))).sort((a,b)=>D[origin][a]-D[origin][b]);
 function nearest(start){
  const pool=new Set(ids),p=[origin];
  while(pool.size){
   const h=p.at(-1);let x=-1;
   for(const i of pool)if(!pre[i].some(j=>pool.has(j))&&(x<0||(rank?rank[i]<rank[x]:D[h][i]<D[h][x])))x=i;
   if(x<0)throw Error('blocked');
   if(p.length===1&&start!=null)x=start;
   p.push(x);pool.delete(x);
  }
  return [...p,T];
 }
 const base=nearest(null);
 if(mode!=='live'||ids.length<2)return first.concat(base.slice(1,-1));
 function score(p){let t=0,b=0;for(let i=1;i<p.length;i++){const a=D[p[i-1]][p[i]];t+=a;if(a>90)b++}return {p,t,b}}
 // Local indices are required for the bounded legal reversal and relocation passes.
 function polish(path){
  const at=new Int32Array(n+2);
  for(let pass=0;pass<Math.min(36,ids.length);pass++){
   path.forEach((x,i)=>at[x]=i);
   let best=1e-8,move=null;
   for(let i=1;i<=ids.length;i++){
    const x=path[i-1],y=path[i],a=path[i+1];
    for(let j=i+1;j<=ids.length;j++){
     const z=path[j],w=path[j+1];if(pre[z].some(v=>members.has(v)&&at[v]>=i))break;
     const gain=D[x][y]+D[z][w]-D[x][z]-D[y][w];
     if(gain>best){best=gain;move=[i,j,true]}
    }
    let lo=0,hi=ids.length+1;
    for(const v of pre[y])if(members.has(v))lo=Math.max(lo,at[v]);
    for(const v of post[y])if(members.has(v))hi=Math.min(hi,at[v]);
    for(let j=lo;j<hi;j++){
     if(j===i||j+1===i)continue;
     const z=path[j],w=path[j+1],gain=D[x][y]+D[y][a]-D[x][a]+D[z][w]-D[z][y]-D[y][w];
     if(gain>best){best=gain;move=[i,j,false]}
    }
   }
   if(!move)break;
   const [i,j,rev]=move;
   if(rev)path.splice(i,j-i+1,...path.slice(i,j+1).reverse());
   else{const [v]=path.splice(i,1);path.splice(j+(j>i?0:1),0,v)}
  }
  return path;
 }
 const ref=score(base),pool=[ref];
 if(tail){
  const order=tail.filter(x=>members.has(x)),seen=new Set();
  if(order.length===ids.length&&order.every(x=>{const ok=!seen.has(x)&&pre[x].every(v=>!members.has(v)||seen.has(v));seen.add(x);return ok}))pool.push(score([origin,...order,T]));
 }
 for(const i of ready.slice(0,5))pool.push(score(polish(nearest(i))));
 const eligible=pool.filter(a=>a.t<=ref.t+1e-8&&a.b<=ref.b);
 const min=Math.min(...eligible.map(a=>a.t));
 const pick=eligible.filter(a=>a.t<=min*1.01+1e-8).sort((a,b)=>a.b-b.b||a.t-b.t)[0];
 return first.concat(pick.p.slice(1,-1));
}
function simulate(g,available,rank,mode,turn){
 const {S,T,D,pre,reach}=g,remain=new Set(available);
 let path=solve(g,remain,S,null,rank,mode==='once'?'live':mode),last=S,cost=0,big=0,red=0,kept=0,lost=0;
 const tick=Math.max(1,Math.floor(available.length/3)),shift=Math.max(2,Math.floor(available.length*.65));
 const add=t=>{cost+=t;if(t>90)big++};
 for(let k=1;path.length;k++){
  const x=path.shift();
  if(!remain.has(x)||!reach.has(x)||pre[x].some(v=>remain.has(v)))throw Error('bad move');
  add(D[last][x]);last=x;remain.delete(x);
  if(path.length===0)break;
  if(k===tick||k===shift){
   const promised=path[0];red++;
   if(k===tick){
    // A deterministic nearby remaining target disappears, mimicking an extra clear.
    let v=promised;for(const j of remain)if(D[x][j]<D[x][v])v=j;
    remain.delete(v);
   }else{
    // Exogenous camera deflection. Only the outgoing cost from this already mined point changes.
    const u=g.actual[x],dot=u.reduce((s,c,i)=>s+c*turn[i],0);
    const v=unit(turn.map((c,i)=>c-dot*u[i])),alpha=35*Math.PI/180;
    const moved=u.map((c,i)=>c*Math.cos(alpha)+v[i]*Math.sin(alpha));
    add(35);D[x]=g.actual.map(d=>angle(moved,d));
   }
   const lock=remain.has(promised)?promised:null;
   if(lock===null)lost++;
   path=mode==='once'?path.filter(i=>remain.has(i)):solve(g,remain,x,lock,rank,mode,path);
   if(lock!==null&&path[0]===lock)kept++;
  }
 }
 if(remain.size)throw Error('incomplete');
 add(D[last][T]);return [cost,big,red,kept,lost];
}
console.log('code,id,station,targets,missing,unreachable,static_deg,static_big,greedy_deg,greedy_big,entry_fixed,entry_live,once_deg,once_big,live_deg,live_big,events,kept,removed');
require('readline').createInterface({input:process.stdin}).on('line',line=>{
 const [code,id,station,prev,pad,next,items]=JSON.parse(line),e=offset(pad,2.27),exit=offset(next,.5);
 const nominal=graph(items,e,sub(offset(pad,.5),offset(prev,2.27)),exit);
 const ideal=solve(nominal,closure(nominal,new Set()),nominal.S,null,null,'live');
 const rank=items.map((_,i)=>ideal.includes(i)?ideal.indexOf(i):items.length+i);
 const eye=[e[0]+.32*rnd()-.16,e[1],e[2]+.32*rnd()-.16],start=heading(),turn=heading();
 const scene=graph(items,eye,start,exit);
 scene.actual=[...items.map(x=>sub(x[1],eye)),start,sub(exit,eye)].map(unit);
 const center=items[Math.floor(rnd()*items.length)][0];
 const absent=new Set(scene.ids.slice().sort((a,b)=>Math.hypot(...sub(items[a][0],center))-Math.hypot(...sub(items[b][0],center))).slice(0,Math.min(items.length-1,Math.ceil(items.length*.05))));
 const active=closure(scene,absent);
 // Matched comparison at entry before extra removals and deflections.
 const entryScore=rank=>{
  const p=solve(scene,active,scene.S,null,rank,rank?'static':'live');
  const path=[scene.S,...p,scene.T];
  return path.slice(1).reduce((v,x,i)=>v+scene.D[path[i]][x],0);
 };
 const test=m=>simulate({...scene,D:scene.D.slice()},active,m==='static'?rank:null,m,turn);
 console.log([code,id,station,items.length,absent.size,items.length-absent.size-active.length,...test('static').slice(0,2),...test('greedy').slice(0,2),entryScore(rank),entryScore(null),...test('once').slice(0,2),...test('live')].join(','));
});
