import {createClient} from '@supabase/supabase-js';
import {readFile,writeFile} from 'node:fs/promises';
import {normalize,aliasKey,makeSnapshot,signSnapshot} from './core.mjs';
import {probe,safeGet} from './probe.mjs';
import {regulatorCandidates} from './feeds.mjs';
import {runHunt,certificateDomains,adDomains,pageLinks,candidateDomain,localJudge} from './hunt.mjs';
import {decodeModel} from '../../tools/detector/features.mjs';
import {selectBlockIps,makeIpSnapshot} from './ips.mjs';
const db=createClient(process.env.SUPABASE_URL||'',process.env.SUPABASE_SERVICE_ROLE_KEY||'',{auth:{persistSession:false,autoRefreshToken:false}});
const checked=async q=>{const {data,error}=await q;if(error)throw Error(error.message);return data;};
async function all(table,select='*'){let rows=[];for(let from=0;;from+=500){const page=await checked(db.from(table).select(select).order('id').range(from,from+499));rows.push(...page);if(page.length<500)break;if(rows.length>100000)throw Error('Dataset exceeds publisher capacity');}return rows;}
const command=process.argv[2];
if(command==='import'){
 const seed=JSON.parse(await readFile(process.argv[3],'utf8'));
 for(const b of seed.brands){const [brand]=await checked(db.from('gambling_brands').upsert({name:b.name,slug:b.slug},{onConflict:'slug'}).select('id'));for(const alias of [b.name,...(b.aliases||[])])await checked(db.from('brand_aliases').upsert({brand_id:brand.id,alias,normalized_alias:aliasKey(alias)},{onConflict:'brand_id,normalized_alias'}));}
 const brands=new Map((await all('gambling_brands')).map(b=>[b.slug,b.id]));
 for(const d of seed.domains){const n=normalize(d.domain);const existing=await checked(db.from('gambling_domains').select('id').eq('domain',n.domain).maybeSingle());let id=existing?.id;
  if(!id){const [created]=await checked(db.from('gambling_domains').insert({domain:n.domain,registrable_domain:n.registrable_domain,brand_id:brands.get(d.brand)||null,confidence:'REVIEW_REQUIRED',active:false,notes:d.notes||''}).select('id'));id=created.id;}
  // Never silently overwrite an administrator's disposition on repeated imports.
  for(const source of d.sources||[])await checked(db.from('domain_sources').upsert({...source,domain_id:id},{onConflict:'domain_id,source_url'}));
  if(!existing&&d.confidence==='CONFIRMED')await checked(db.from('gambling_domains').update({confidence:d.confidence,active:true,last_verified:new Date().toISOString(),domain_type:'primary'}).eq('id',id));
 }
 console.log('Imported seed evidence; existing review decisions preserved.');
}else if(command==='discover'){
 const url='https://www.gamblingcommission.gov.uk/downloads/business-licence-register-domain-names.csv';
 const response=await safeGet(url,{maxBytes:4*1024*1024,timeout:15000});if(response.status!==200)throw Error('Feed unavailable');
 const candidates=regulatorCandidates(response.text);if(!candidates.length||candidates.length>20000)throw Error('Unexpected feed size');
 for(const n of candidates){await checked(db.from('gambling_domains').upsert({domain:n.domain,registrable_domain:n.registrable_domain,notes:'Regulator feed discovery; requires review of site purpose.'},{onConflict:'domain',ignoreDuplicates:true}));const row=await checked(db.from('gambling_domains').select('id').eq('domain',n.domain).single());await checked(db.from('domain_sources').upsert({domain_id:row.id,source_name:'UKGC discovery feed',source_url:url,source_type:'discovery',verified:false,evidence_summary:'Active register domain; account '+n.account+'. A reviewer must verify site purpose before promotion.'},{onConflict:'domain_id,source_url',ignoreDuplicates:true}));}
 console.log('Discovered',candidates.length,'feed candidates; no automatic activation.');
}else if(command==='probe'){
 const brands=(await all('gambling_brands','*,brand_aliases(alias)')).map(b=>({...b,aliases:b.brand_aliases.map(a=>a.alias)}));const rows=await checked(db.from('gambling_domains').select('*').order('last_seen').limit(100));const known=new Set((await all('gambling_domains')).filter(r=>r.active).map(r=>r.domain));
 for(const row of rows){let observation;try{observation=await probe(row.domain,brands,known);}catch(e){observation={dns_status:'probe_failed',classification:{error:e.message,confidence:'REVIEW_REQUIRED'}};}
  const {chain,apk_hosts,...stored}=observation;stored.classification={...stored.classification,redirect_chain:chain||[],apk_hosts:apk_hosts||[]};await checked(db.from('domain_observations').insert({...stored,domain_id:row.id,hostname:row.domain}));await checked(db.from('gambling_domains').update({last_seen:new Date().toISOString()}).eq('id',row.id));
  // Redirect and APK hosts are discovery signals, never automatically verified mirrors.
  for(const host of [stored.redirect_target,...(apk_hosts||[])].filter(Boolean)){const n=normalize(host);await checked(db.from('gambling_domains').upsert({domain:n.domain,registrable_domain:n.registrable_domain,notes:'Discovered by public probe of '+row.domain},{onConflict:'domain',ignoreDuplicates:true}));}
 }
 console.log('Probed',rows.length,'domains; no automated promotion to active.');
}else if(command==='publish'){
 const latest=await checked(db.from('blocklist_versions').select('version,public_key,domains').order('version',{ascending:false}).limit(1));
 const rows=await all('gambling_domains','*,sources:domain_sources(*),gambling_brands(name)');
 const snapshot=makeSnapshot(rows.map(r=>({...r,brand:r.gambling_brands?.name||null})),Number(latest[0]?.version||0)+1);
 const pem=await readFile(process.env.SAFENEST_SIGNING_KEY_FILE,'utf8');const signed=signSnapshot(snapshot,pem);
 if(latest[0]&&latest[0].public_key.trim()!==signed.public_key.trim())throw Error('Key rotation requires explicit client pin migration');
 if(latest[0]&&snapshot.domains.length<latest[0].domains.length*0.8)throw Error('More than 20% removal: review before release');
 const {payload,...record}=signed;await checked(db.from('blocklist_versions').insert({...record,domain_count:record.domains.length}));
 if(process.env.SAFENEST_OUTPUT_FILE)await writeFile(process.env.SAFENEST_OUTPUT_FILE,signed.envelope,{flag:'wx'});
 console.log('Published signed revision',snapshot.version,'with',snapshot.domains.length,'domains');
 // Signed IP list from the last 30 days of probes of the domains just published.
 const published=new Set(snapshot.domains.map(d=>d.domain)),since=new Date(Date.now()-30*86400000).toISOString();
 const observations=[];for(let from=0;;from+=1000){const page=await checked(db.from('domain_observations').select('hostname,resolved_ips').gte('observed_at',since).order('id').range(from,from+999));observations.push(...page.filter(o=>published.has(o.hostname)).map(o=>({domain:o.hostname,resolved_ips:o.resolved_ips})));if(page.length<1000||from>200000)break;}
 const exclusions=(await readFile(new URL('../../data/blocklists/ip-exclusions.txt',import.meta.url),'utf8')).split('\n');
 const chosen=selectBlockIps(observations,{exclusions});
 const lastIps=await checked(db.from('ip_blocklist_versions').select('version,ip_count').order('version',{ascending:false}).limit(1));
 if(lastIps[0]&&chosen.length<lastIps[0].ip_count*0.5)console.warn('IP list shrank by more than half; review before trusting it');
 const ipSnapshot=makeIpSnapshot(chosen,Number(lastIps[0]?.version||0)+1);const ipSigned=signSnapshot(ipSnapshot,pem);
 await checked(db.from('ip_blocklist_versions').insert({version:ipSnapshot.version,generated_at:ipSnapshot.generated_at,expires_at:ipSnapshot.expires_at,ip_count:ipSnapshot.ips.length,checksum:ipSnapshot.checksum,ips:chosen,envelope:ipSigned.envelope,public_key:ipSigned.public_key}));
 console.log('Published signed IP list',ipSnapshot.version,'with',ipSnapshot.ips.length,'addresses');
}else if(command==='hunt'){
 // Daily: collect candidates, check each (detector model + server-side page probe), promote clear cases.
 const model=decodeModel(await readFile(new URL('../../android/app/src/main/assets/detector/web_model.bin',import.meta.url)));
 const brandRows=await readFile(new URL('../../android/app/src/main/assets/blocked_apps/gambling_app_brands.txt',import.meta.url),'utf8');
 const brands=[...new Set(brandRows.split('\n').map(l=>l.replace(/#.*/,'').trim().toLowerCase().replace(/[^a-z0-9]/g,'')).filter(b=>b.length>=4))];
 const known=new Set((await all('gambling_domains','id,domain,active')).filter(r=>r.active).map(r=>r.domain));
 const candidates=[];
 // 1. Phone reports, most-reported first.
 const reports=await checked(db.from('detection_reports').select('id,kind,value,report_count').eq('status','new').in('kind',['web','link']).order('report_count',{ascending:false}).limit(400));
 for(const r of reports)candidates.push(r.kind==='web'?{domain:candidateDomain(r.value),source:'SafeNest phone detector',source_type:'detector',source_url:'https://'+r.value,report_id:r.id}:{link:r.value,source:'ad or post shared by a SafeNest user',source_type:'community',source_url:r.value.startsWith('https://')?r.value:'https://mysafenestbd.com/report',report_id:r.id});
 // 2. New certificates for known brands (rotating through the brand list, 40 a day).
 const day=Math.floor(Date.now()/86400000),since=Date.now()-3*86400000;
 for(let i=0;i<Math.min(40,brands.length);i++){const brand=brands[(day*40+i)%brands.length];const url='https://crt.sh/?q=%25'+encodeURIComponent(brand)+'%25&output=json&exclude=expired';
  try{const res=await safeGet(url,{maxBytes:6*1024*1024,timeout:30000});if(res.status!==200)continue;for(const d of certificateDomains(JSON.parse(res.text),[brand],since))candidates.push({domain:d,source:'Certificate Transparency (crt.sh)',source_type:'certificate',source_url:url});}catch(e){console.warn('crt.sh',brand,e.message);}}
 // 3. Meta Ad Library (EU/UK-reached ads only; see hunt.mjs).
 if(process.env.META_AD_LIBRARY_TOKEN){const countries=JSON.stringify((process.env.META_AD_COUNTRIES||'GB,DE,FR,IT,ES,NL,SE,FI,IE').split(','));
  for(const term of (process.env.META_AD_TERMS||'casino bonus,cricket betting,online casino,sports betting,'+brands.slice(0,20).join(',')).split(',')){
   const url='https://graph.facebook.com/v21.0/ads_archive?'+new URLSearchParams({search_terms:term.trim(),ad_reached_countries:countries,ad_active_status:'ACTIVE',fields:'ad_creative_link_captions,ad_creative_link_titles,page_name',limit:'100',access_token:process.env.META_AD_LIBRARY_TOKEN});
   try{const res=await safeGet(url,{maxBytes:4*1024*1024,timeout:30000});if(res.status!==200)continue;for(const d of adDomains(JSON.parse(res.text).data))candidates.push({domain:d,source:'Meta Ad Library',source_type:'social',source_url:'https://www.facebook.com/ads/library/?q='+encodeURIComponent(term.trim())});}catch(e){console.warn('meta ads',term,e.message);}}}
 // 4. Public Telegram channels promoters use.
 for(const channel of (process.env.TELEGRAM_CHANNELS||'').split(',').map(c=>c.trim()).filter(c=>/^[A-Za-z0-9_]{5,32}$/.test(c))){const url='https://t.me/s/'+channel;
  try{const res=await safeGet(url,{maxBytes:2*1024*1024,timeout:20000});if(res.status!==200)continue;for(const link of pageLinks(res.text))candidates.push({link,source:'Telegram channel '+channel,source_type:'social',source_url:url});}catch(e){console.warn('telegram',channel,e.message);}}
 const brandObjects=(await all('gambling_brands','*,brand_aliases(alias)')).map(b=>({...b,aliases:b.brand_aliases.map(a=>a.alias)}));
 const store={
  existing:async domain=>checked(db.from('gambling_domains').select('id,confidence').eq('domain',domain).maybeSingle()),
  candidate:async(domain,c,text,observation)=>{const n=normalize(domain);
   await checked(db.from('gambling_domains').upsert({domain:n.domain,registrable_domain:n.registrable_domain,notes:'Hunter candidate; '+c.source},{onConflict:'domain',ignoreDuplicates:true}));
   const row=await checked(db.from('gambling_domains').select('id').eq('domain',n.domain).single());
   await checked(db.from('domain_sources').upsert({domain_id:row.id,source_name:c.source.slice(0,200),source_url:c.source_url,source_type:c.source_type,verified:false,evidence_summary:text.slice(0,2000)},{onConflict:'domain_id,source_url',ignoreDuplicates:true}));
   const {chain,apk_hosts,...stored}=observation;stored.classification={...(stored.classification||{}),redirect_chain:chain||[],apk_hosts:apk_hosts||[]};
   await checked(db.from('domain_observations').insert({...stored,domain_id:row.id,hostname:n.domain}));
   return row.id;},
  promote:async(id,domain,mirror,text)=>{const now=new Date().toISOString();
   await checked(db.from('domain_sources').upsert({domain_id:id,source_name:'SafeNest hunter',source_url:'https://'+domain,source_type:'detector',verified:true,evidence_summary:text.slice(0,2000),last_checked:now},{onConflict:'domain_id,source_url'}));
   await checked(db.from('gambling_domains').update({confidence:'HIGH',active:true,last_verified:now,domain_type:mirror?'mirror':'primary'}).eq('id',id).in('confidence',['REVIEW_REQUIRED','SUSPECTED']));},
  markReport:async(id,status,result)=>checked(db.from('detection_reports').update({status,result}).eq('id',id)),
 };
 // Optional local text model (LM Studio: http://localhost:1234/v1, Ollama: http://localhost:11434/v1) for borderline pages.
 const judge=process.env.LOCAL_LLM_URL?localJudge({url:process.env.LOCAL_LLM_URL,model:process.env.LOCAL_LLM_MODEL||'local-model',apiKey:process.env.LOCAL_LLM_KEY||''}):null;
 const summary=await runHunt({candidates,model,brands,known,store,judge,limit:Number(process.env.HUNT_LIMIT||300),log:console.warn,
  probe:domain=>probe(domain,brandObjects,known),
  resolveLink:async url=>{let current=url;for(let i=0;i<5;i++){const res=await safeGet(current,{maxBytes:262144,timeout:10000});if(res.status>=300&&res.status<400&&res.location){current=new URL(res.location,current).href;continue;}break;}return new URL(current).hostname;}});
 console.log(JSON.stringify({candidates:candidates.length,checked:summary.checked,judged_by_local_model:summary.judged||0,promoted:summary.promoted.length,review:summary.review.length,rejected:summary.rejected.length,skipped:summary.skipped,failed:summary.failed,new_blocks:summary.promoted}));
}else{throw Error('Usage: node src/cli.mjs import <seed.json> | discover | probe | hunt | publish');}
