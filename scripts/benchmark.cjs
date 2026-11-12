// Read/generation diagnostic. Use only scripts/load-fixture.sql on an isolated local server.
const fs = require('node:fs');
const base = process.env.LOAD_BASE_URL || 'http://127.0.0.1:18082';
const password = process.env.LOAD_PASSWORD;
if (!password) throw new Error('Set LOAD_PASSWORD for the synthetic fixture accounts');
// Counts must come from the caller's SQL preflight; never guess after repeated runs.
const fixture = process.env.LOAD_FIXTURE_INFO ? JSON.parse(process.env.LOAD_FIXTURE_INFO) : null;
const expectedFeedItems=process.env.LOAD_EXPECT_FEED_ITEMS===undefined?null:Number(process.env.LOAD_EXPECT_FEED_ITEMS);
const readsPerUser=Number(process.env.LOAD_READS_PER_USER||20);
if(!Number.isInteger(readsPerUser)||readsPerUser<4||readsPerUser>500) throw new Error('LOAD_READS_PER_USER must be an integer from 4 to 500');
async function request(session,path,method='GET',body,headers={}) {
  const start=performance.now();
  const r=await fetch(base+'/api/v1'+path,{method,headers:{Cookie:session.cookie,'Content-Type':'application/json',...(method!=='GET'?{'X-CSRF-TOKEN':session.token}:{}),...headers},body:body===undefined?undefined:JSON.stringify(body),signal:AbortSignal.timeout(30000)});
  const set=r.headers.get('set-cookie');if(set)session.cookie=set.split(';')[0];
  let value;
  try { value=await r.json(); } catch { throw new Error(method+' '+path+' HTTP '+r.status+' returned a non-JSON response'); }
  if(!r.ok)throw new Error(method+' '+path+' HTTP '+r.status+' '+value.code+(value.traceId?' traceId='+value.traceId:''));
  return {value,ms:performance.now()-start};
}
function stats(samples){const sorted=[...samples].sort((a,b)=>a-b);return {requests:sorted.length,p50Ms:+sorted[Math.ceil(sorted.length*.5)-1].toFixed(2),p95Ms:+sorted[Math.ceil(sorted.length*.95)-1].toFixed(2),maxMs:+sorted.at(-1).toFixed(2)};}
(async()=>{
  const sessions=await Promise.all(Array.from({length:20},async(_,n)=>{
    const s={cookie:'',token:''};s.token=(await request(s,'/auth/csrf')).value.csrfToken;
    await request(s,'/auth/login','POST',{login:'load_user_'+(n+1),password});s.token=(await request(s,'/auth/csrf')).value.csrfToken;
    s.plan=(await request(s,'/meal-plans')).value.items[0].id;return s;
  }));
  const samples=[],byRoute={feed:[],list:[],detail:[],shopping:[]};await Promise.all(sessions.map(async s=>{for(let i=0;i<readsPerUser;i++){
    const routes=['/dishes/feed?limit=20','/meal-plans','/meal-plans/'+s.plan,'/meal-plans/'+s.plan+'/shopping-list'];
    const result=await request(s,routes[i%routes.length]);
    if(i%routes.length===0 && expectedFeedItems!==null && result.value.items.length!==expectedFeedItems)
      throw new Error('Feed contained '+result.value.items.length+' cards; expected '+expectedFeedItems);
    const ms=result.ms;
    samples.push(ms);byRoute[['feed','list','detail','shopping'][i%routes.length]].push(ms);
  }}));
  const readByRoute=Object.fromEntries(Object.entries(byRoute).map(([route,values])=>[route,stats(values)]));
  console.log(JSON.stringify({phase:'reads-completed',read:stats(samples),readByRoute}));
  const parts=new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Yekaterinburg',year:'numeric',month:'2-digit',day:'2-digit'}).formatToParts(new Date());
  const startDate=['year','month','day'].map(k=>parts.find(p=>p.type===k).value).join('-');
  const generation=await Promise.all(sessions.map(async s=>(await request(s,'/meal-plans/generate','POST',{startDate,daysCount:7},{'Idempotency-Key':require('node:crypto').randomUUID()})).ms));
  const report={measuredAt:new Date().toISOString(),concurrentUsers:20,readsPerUser,fixture,expectedFeedItems,read:stats(samples),readByRoute,generation:stats(generation),notes:'Synthetic diagnostic on developer machine. Container resource limits must be recorded separately; Windows/Docker Desktop overhead is not included. Login and initial menu listing are excluded; individual routes are not explicitly warmed up. Fixture counts are caller-supplied SQL preflight data, or null if not supplied.'};
  fs.writeFileSync('.cache/load-report.json',JSON.stringify(report,null,2));console.log(JSON.stringify(report,null,2));
})().catch(e=>{console.error(e.message);process.exitCode=1});
