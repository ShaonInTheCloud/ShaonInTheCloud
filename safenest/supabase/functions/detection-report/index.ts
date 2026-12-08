import {handleDetectionReport} from './handler.mjs';
import {serviceRpc} from '../_shared/payments.mjs';
const env={SUPABASE_URL:Deno.env.get('SUPABASE_URL'),SUPABASE_SERVICE_ROLE_KEY:Deno.env.get('SUPABASE_SERVICE_ROLE_KEY'),SUPABASE_SECRET_KEYS:Deno.env.get('SUPABASE_SECRET_KEYS'),
  SUPABASE_ANON_KEY:Deno.env.get('SUPABASE_ANON_KEY'),SAFENEST_PUBLISHABLE_KEY:Deno.env.get('SAFENEST_PUBLISHABLE_KEY')};
Deno.serve((req: Request)=>handleDetectionReport(req,env,{rpc:serviceRpc(env)}));
