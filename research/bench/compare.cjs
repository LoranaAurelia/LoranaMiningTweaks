'use strict';
// Offline analysis only. Restricted model: one fixed aim per block, full unit boxes,
// only station-owned targets, no respawns. Discard ambiguous targets that conflict
// with the supplied peeling order. No game input or camera control.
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
function run([code,key,station,prev,pad,next,items]){
 const n=items.length,S=n,T=n+1,eye=offset(pad,2.27);
 const rays=items.map(([,p])=>sub(p,eye));
 const dirs=[...rays,sub(offset(pad,.5),offset(prev,2.27)),sub(offset(next,.5),eye)].map(unit);
 const D=dirs.map(a=>Float64Array.from(dirs,b=>angle(a,b)));
 const ids=items.map((_,i)=>i),L=items.map(x=>x[2]),pre=ids.map(()=>[]),post=ids.map(()=>[]);
 for(const i of ids){
  const first=entry(eye,rays[i],items[i][0]);
  if(!Number.isFinite(first)||first>1+1e-7)return ['invalid_ray'];
  for(const j of ids)if(i!==j&&entry(eye,rays[i],items[j][0])<first-1e-8){
   if(L[j]>=L[i])return ['ambiguous'];
   pre[i].push(j);post[j].push(i);
  }
 }
 function score(path){let total=0,big=0;for(let i=1;i<path.length;i++){const a=D[path[i-1]][path[i]];total+=a;if(a>90)big++}return [total,big]}
 function greedy(layered,first=-1){
  const deg=pre.map(a=>a.length),ready=new Set(ids.filter(i=>!deg[i])),path=[S];
  while(ready.size){
   const last=path.at(-1);let x=-1;
   for(const i of ready)if(x<0||(layered&&L[i]!==L[x]?L[i]<L[x]:D[last][i]<D[last][x]))x=i;
   if(last===S&&first>=0)x=first;
   path.push(x);ready.delete(x);for(const j of post[x])if(--deg[j]===0)ready.add(j);
  }
  return [...path,T];
 }
 function improve(p){
  // Reverse a segment only if it contains no precedence edge. Bound checks
  // against the first internal edge allow an early break for longer segments.
  const at=new Int32Array(n+2);
  for(let pass=0;pass<Math.min(n,48);pass++){
   p.forEach((x,i)=>at[x]=i);
   let gain=1e-8,a=-1,b=-1;
   for(let i=1;i<n;i++){
    const x=p[i-1],y=p[i];
    for(let j=i+1;j<=n;j++){
     const z=p[j],w=p[j+1];if(pre[z].some(v=>at[v]>=i))break;
     const g=D[x][y]+D[z][w]-D[x][z]-D[y][w];
     if(g>gain){gain=g;a=i;b=j}
    }
   }
   if(a<0)break;p.splice(a,b-a+1,...p.slice(a,b+1).reverse());
  }
  p.forEach((x,i)=>at[x]=i);
  if(new Set(p).size!==n+2||ids.some(i=>pre[i].some(j=>at[j]>=at[i])))throw Error('invalid path');
  return p;
 }
 // Move one target between its last prerequisite and first dependent.
 function relocate(p){
  const at=new Int32Array(n+2);
  for(let pass=0;pass<Math.min(32,n);pass++){
   p.forEach((x,i)=>at[x]=i);
   let best=1e-8,from=-1,to=-1;
   for(let i=1;i<=n;i++){
    const v=p[i],a=p[i-1],b=p[i+1];
    const saved=D[a][v]+D[v][b]-D[a][b];
    let lo=0,hi=n+1;
    for(const x of pre[v])lo=Math.max(lo,at[x]);
    for(const x of post[v])hi=Math.min(hi,at[x]);
    for(let j=lo;j<hi;j++){
     if(j===i||j+1===i)continue;
     const x=p[j],y=p[j+1],gain=saved+D[x][y]-D[x][v]-D[v][y];
     if(gain>best){best=gain;from=i;to=j}
    }
   }
   if(from<0)break;
   const [v]=p.splice(from,1);p.splice(to+(from>to?1:0),0,v);
  }
  return p;
 }
 const strict=greedy(true),base=greedy(false);
 const pool=[];
 function add(p){
  const pos=new Int32Array(n+2);p.forEach((x,i)=>pos[x]=i);
  if(p.length!==n+2||new Set(p).size!==n+2||p[0]!==S||p.at(-1)!==T||ids.some(i=>pre[i].some(j=>pos[j]>=pos[i])))throw Error('invalid');
  pool.push(score(p));
 }
 add(base);let best=score(base);
 const seeds=ids.filter(i=>!pre[i].length).sort((a,b)=>D[S][a]-D[S][b]).slice(0,6);
 for(const p of [strict,...seeds.map(i=>greedy(false,i))]){
  const q=improve(p.slice()),candidate=score(q);add(q);
  add(improve(relocate(q.slice())));
  add(improve(relocate(p.slice())));
  if(candidate[0]<best[0])best=candidate;
 }
 let exact='';
 if(n<=20){
  const masks=pre.map(xs=>xs.reduce((a,x)=>a|(1<<x),0)),memo=new Map(),all=(1<<n)-1;
  function dp(mask,h){
   if(mask===all)return D[h][T];
   const k=mask*32+h;if(memo.has(k))return memo.get(k);
   if(memo.size>30000)throw 'budget';
   let best=Infinity;
   for(const i of ids)if(!(mask&(1<<i))&&!(masks[i]&~mask))best=Math.min(best,D[h][i]+dp(mask|(1<<i),i));
   memo.set(k,best);return best;
  }
  try{exact=dp(0,S)}catch(e){if(e!=='budget')throw e}
  if(exact!==''){
   let mask=0,h=S;const path=[S];
   while(mask!==all){
    const i=ids.find(i=>!(mask&(1<<i))&&!(masks[i]&~mask)&&Math.abs(D[h][i]+dp(mask|(1<<i),i)-dp(mask,h))<1e-7);
    path.push(i);mask|=1<<i;h=i;
   }
   path.push(T);add(path);
  }
  if(exact!==''&&best[0]<exact-1e-6)throw Error('bound');
 }
 const g=score(base),machine=pool.reduce((a,b)=>a[0]<=b[0]?a:b);
 const safe=pool.filter(x=>x[0]<=g[0]+1e-8&&x[1]<=g[1]);
 const min=Math.min(...safe.map(x=>x[0]));
 const human=safe.filter(x=>x[0]<=1.01*min+1e-8).sort((a,b)=>a[1]-b[1]||a[0]-b[0])[0];
 if(exact!==''&&Math.abs(machine[0]-exact)>1e-6)throw Error('exact');
 return ['ok',pre.reduce((s,a)=>s+a.length,0),...score(strict),...score(base),...best,exact,...machine,...human];
}
console.log('code,id,station,blocks,status,edges,layer_deg,layer_big,greedy_deg,greedy_big,search_deg,search_big,exact_deg,best_deg,best_big,comfort_deg,comfort_big');
require('readline').createInterface({input:process.stdin}).on('line',s=>{
 const a=JSON.parse(s);console.log([...a.slice(0,3),a[6].length,...run(a)].join(','));
});
