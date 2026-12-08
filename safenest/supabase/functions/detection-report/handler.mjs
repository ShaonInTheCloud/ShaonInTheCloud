import {readLimitedBody} from '../_shared/payments.mjs';
// Receives what phones' live detectors flagged, and links users shared from ads or posts.
// Anonymous by design: no account, IP address or device ID is read or stored. A report only queues a
// name for the daily hunter, which must find gambling content itself before anything is blocked.
const WEB=/^[a-z0-9-]+(\.[a-z0-9-]+)+$/,APP=/^[a-z_][a-z0-9_]*(\.[a-z_][a-z0-9_]*)+$/,LINK=/^https?:\/\/[^\s]+$/;
export function validReport(r){
  if(!r||typeof r!=='object'||Array.isArray(r))return null;
  const keys=Object.keys(r);if(keys.some(k=>!['kind','value','label','score','model_revision','blocked'].includes(k)))return null;
  const {kind,value}=r;if(typeof value!=='string')return null;
  if(kind==='web'){if(value.length>253||!WEB.test(value))return null;}
  else if(kind==='app'||kind==='vpn_app'){if(value.length>255||!APP.test(value))return null;}
  else if(kind==='link'){if(value.length>512||!LINK.test(value))return null;try{const u=new URL(value);if(u.username||u.password)return null;}catch{return null;}}
  else return null;
  const label=r.label===undefined?null:r.label;
  if(label!==null&&(typeof label!=='string'||label.length>80||/[\u0000-\u001f\u007f]/.test(label)))return null;
  const score=r.score===undefined?0:r.score;if(typeof score!=='number'||!(score>=0&&score<=1))return null;
  const rev=r.model_revision===undefined?0:r.model_revision;if(!Number.isSafeInteger(rev)||rev<0)return null;
  const blocked=r.blocked===undefined?false:r.blocked;if(typeof blocked!=='boolean')return null;
  return {kind,value,label,score,model_revision:rev,blocked};
}
export async function handleDetectionReport(req,env,{rpc}={}){
  const headers={'Content-Type':'application/json','Cache-Control':'no-store'};
  const json=(body,status=200)=>new Response(JSON.stringify(body),{status,headers});
  if(req.method!=='POST')return json({error:'method_not_allowed'},405);
  const accepted=[env.SAFENEST_PUBLISHABLE_KEY,env.SUPABASE_ANON_KEY].filter(Boolean);
  if(!accepted.length||!accepted.includes(req.headers.get('apikey')||''))return json({error:'api_key_required'},401);
  let body;
  try{body=JSON.parse(await readLimitedBody(req,16384));}catch{return json({error:'invalid_request'},400);}
  if(!body||Array.isArray(body)||Object.keys(body).length!==1||!Array.isArray(body.reports)||body.reports.length<1||body.reports.length>25)return json({error:'invalid_request'},400);
  const reports=body.reports.map(validReport);
  if(reports.some(r=>r===null))return json({error:'invalid_report'},400);
  try{return json(await rpc('record_detection_reports',{p_reports:reports}));}catch{return json({error:'reports_unavailable'},503);}
}
