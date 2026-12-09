(function(){
'use strict';
// Small DOM and formatting helpers shared by the register screens.
const $=s=>document.querySelector(s);
// Read sample records and workflow copy through their dedicated modules.
const {ITEMS,EMPLOYEES,REASONS,TENDERS,TENDER_CODES,FIELDS,COUNTRIES,WINDOW,VOID_REASONS,PRICE_REASONS,DISCOUNT_REASONS,POST_VOID_REASONS,NO_SALE_REASONS,PAID_OUT_REASONS,ITEM_CONDITIONS}=window.PosDemoData;
const {STEPS,NOW,CONNECTED_NOW,STEPMAP}=window.PosWorkflow;
// Features PosSim does not support stay in the code; in connected mode they are switched off.
const CFG=window.PosConfig;
const allows=f=>!CFG||CFG.allows(f);
const offMsg=f=>'Not available when connected to PosSim: '+(CFG?CFG.label(f):f)+'.';
// Connected mode sends sign-on, customer and receipt lookups, and the return itself to PosSim.
const PSA=window.PosSimApi;
const CONN=()=>!!(CFG&&CFG.isConnected()&&PSA);
// Escape values before placing sample or user-entered text into generated HTML.
const esc=s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
// Format currency consistently and round calculations to cents.
const r2=n=>Math.round((n+Number.EPSILON)*100)/100;
const num=n=>Math.abs(r2(n)).toLocaleString('en-US',{minimumFractionDigits:2,maximumFractionDigits:2});
const money=n=>n<0?'($'+num(n)+')':'$'+num(n);
const plain=n=>'$'+num(n);

// Create the complete in-memory register state used for one simulation session.
function fresh(){return {screen:'signOnId',cart:[],cust:null,txn:160,sel:0,found:[],form:{},country:'US',cIdx:0,sale:null,picks:[],retKind:'blind',ovr:{},rcpt:'',ri:{gift:'No'},msg:'',msgBack:'receiptFind',pickSel:[],multi:[],hit:-1,pend:null,reasonIdx:0,reason:'',comment:'',override:null,cardErr:false,tIdx:0,tender:null,from:'sale',err:'',last:null,log:[],cashFresh:true,signedInEmployee:null,pendingEmployee:null,commissionedAssociate:null,associateSel:0,ui:null,training:false,history:[],scanKeys:[],scanSource:null,chg:-1,chgPrice:0,disc:null,pv:null,tillFrom:'signon',condIdx:0,condition:null,custChange:null,approval:null,assess:null,busy:null,review:null,px:null,custSales:null,reauth:false};}
// Hold active transaction state, rendered key definitions, and current screen data.
let S=fresh(), KEYS=[], DEF={};

// Add a timestamped event to the visible demo activity feed, capped at 60 entries.
function addLog(tag,msg){const d=new Date();S.log.unshift({t:d.toLocaleTimeString('en-US',{hour12:false}),tag,msg});if(S.log.length>60)S.log.pop();}
// Record durable structured events alongside the short visible activity feed.
// Pass txn as null for events that belong to no transaction (for example training_mode_enter).
function recordEvent(type,details,txn){if(!window.PosEvents)return;details=details||{};if(S.training)details.trainingMode=true;window.PosEvents.record(type,details,{screen:S.screen,transactionId:txn===undefined?S.txn:txn});}
// Connected mode: forward catalog events to PosSim's activity log in the background (possim-events.js).
const PSE=window.PossimEvents&&PSA?window.PossimEvents:null;
// This register's workstation. Blind returns and POS events both use it. PosSim prices the lines.
const WORKSTATION={organizationId:'1',storeId:'104',registerId:'1',tillId:'1'};
// PosSim has no product-list API. These match DemoTransactionLoader seed SKUs for blind-return chips only.
const CATALOGUE_SKUS=[['BOTTLE-003','Water Bottle'],['NIKE-002','Running Shoes'],['SONY-001','Sony Headphones'],['JACKET-004','Winter Jacket']];
if(PSE)PSE.configure({
  enabled:()=>CONN(),
  operatorId:()=>S.signedInEmployee&&S.signedInEmployee.possim?S.signedInEmployee.id:null,
  register:()=>({organizationId:WORKSTATION.organizationId,storeId:WORKSTATION.storeId,workstationId:WORKSTATION.registerId,tillId:WORKSTATION.tillId}),
  returnId:()=>S.px&&S.px.returnId?S.px.returnId:null,
  send:events=>PSA.postEvents(events),
  log:msg=>addLog('EVENTS',msg)
});
// Send what is queued under this employee, then end the PosSim session. Neither blocks the register.
function possimSignOff(){const id=S.signedInEmployee&&S.signedInEmployee.id;(PSE?PSE.flushNow(2000,id):Promise.resolve()).then(()=>PSA.logout()).catch(()=>{});}
if(window.PosEvents)window.PosEvents.setContext({screen:()=>S.screen,transactionId:()=>S.txn,actor:()=>S.signedInEmployee?{id:S.signedInEmployee.id,role:S.signedInEmployee.possim?(S.signedInEmployee.role||'cashier'):'cashier',identitySource:S.signedInEmployee.possim?'possim-session':'demo-login-not-authenticated'}:{id:null,role:'cashier',identitySource:'demo-placeholder-not-authenticated'}});
// Show a temporary status message for validation and unavailable demo actions.
let tt;function toast(m){const t=$('#toast');t.textContent=m;t.classList.add('show');clearTimeout(tt);tt=setTimeout(()=>t.classList.remove('show'),2600);}
const NA=()=>toast('That key is not part of this simulation.');
// Open one of the shared prompts (option list, entry box, yes/no or message) under a named screen.
function show(name,ui){S.ui=Object.assign({name:name,idx:0},ui);S.err='';go(name);}
const codeLabels=list=>list.map(r=>r[0]+' - '+r[1]);
const reasonName=code=>{const r=REASONS.find(x=>x[0]===code);return r?r[1]:code;};
const tenderCode=name=>TENDER_CODES[name]||name;
const condName=code=>{const c=ITEM_CONDITIONS.find(x=>x[0]===code);return c?c[1]:code;};
const isoDate=d=>new Date(d).toISOString().slice(0,10);
// Run a PosSim call behind the waiting overlay. The caller checks S is still the same
// transaction (gen) afterwards, because Restart simulation can replace it meanwhile.
async function withBusy(title,msg,task){S.busy={title,msg};render();try{return await task();}finally{S.busy=null;}}
const stale=gen=>S!==gen;
// Map PosSim records onto the register's customer and receipt shapes.
function toPosCustomer(c){
  const p=String(c.name||'').trim().split(/\s+/).filter(Boolean);
  return {id:String(c.customerId),possimId:c.customerId,first:p.length>1?p.slice(0,-1).join(' '):'',last:p.length?p[p.length-1]:'',company:'',email:c.email||'',phone:c.phone||'',address:'',city:'',state:'',postal:'',since:'',history:[],activity:[],country:'US'};
}
const daysSince=d=>Math.max(0,Math.floor((Date.now()-Date.parse(d+'T12:00:00Z'))/864e5));
function toPosSale(t,custId){
  return {no:String(t.receiptNumber),id:t.transactionId,store:String(t.storeId),reg:String(t.registerId),barcode:String(t.receiptNumber),businessDate:t.businessDate,daysAgo:daysSince(t.businessDate),tender:null,cust:custId||null,lines:[]};
}
// Purchases come one line per row; group them into receipts. Remaining qty is PosSim's refundableQuantity.
function salesFromPurchases(rows,custId){
  const by=new Map();
  rows.forEach(p=>{let s=by.get(p.transactionId);if(!s){s=toPosSale(p,custId);by.set(p.transactionId,s);}
    const qty=Number(p.quantity),refundable=Number(p.refundableQuantity);
    s.lines.push({no:p.sku,lineId:p.lineId,name:p.description,qty,paid:Number(p.actualUnitPrice),refundable,returned:Math.max(0,qty-refundable)});});
  return [...by.values()];
}
// The receipt objects the register can see: the demo fixtures, or what PosSim returned.
function findSale(no){if(!CONN())return PosApi.findSaleByNumber(no);if(S.px&&S.px.sale&&S.px.sale.no===no)return S.px.sale;return (S.custSales||[]).find(s=>s.no===no)||null;}
function customerSales(){return CONN()?(S.custSales||[]):PosApi.listSalesForCustomer(S.cust&&S.cust.id);}

// Calculate discounts, return amounts, taxes, and totals for the current cart.
function calc(){
  const lines=S.cart.map(l=>Object.assign({},l));
  const sales=lines.filter(l=>l.type==='sale');
  const elig=sales.reduce((a,l)=>a+l.price*l.qty,0);
  if(elig>=500){let left=50;sales.forEach((l,i)=>{l.disc=i===sales.length-1?r2(left):r2(50*l.price/elig);left=r2(left-l.disc);});}
  lines.forEach(l=>{const md=Math.min(l.mdisc||0,l.price*l.qty);l.ext=l.type==='return'?-r2(l.price*l.qty-md):r2(l.price*l.qty-(l.disc||0)-md);l.tax=l.type==='return'&&CONN()?0:r2(l.ext*0.08);});// PosSim refunds the price paid, with no tax, so connected returns carry none.
  const subtotal=r2(lines.reduce((a,l)=>a+l.ext,0));
  const tax=r2(lines.reduce((a,l)=>a+l.tax,0));
  return {lines,subtotal,tax,total:r2(subtotal+tax),items:sales.reduce((a,l)=>a+l.qty,0)};
}

// Inline register icons used in the tab bar.
const ICONS={
  info:'<svg viewBox="0 0 32 32" width="30" height="30"><circle cx="16" cy="16" r="14" fill="currentColor"/><rect x="14.5" y="14" width="3" height="9" fill="var(--m)"/><circle cx="16" cy="9.5" r="1.8" fill="var(--m)"/></svg>',
  coupons:'<svg viewBox="0 0 32 32" width="34" height="30"><rect x="2" y="6" width="28" height="20" rx="2" fill="currentColor"/><path d="M7 11v10M10 11v10M14 11v10M17 11v10M22 11v10M25 11v10" stroke="var(--m)" stroke-width="1.6"/></svg>',
  messages:'<svg viewBox="0 0 32 32" width="34" height="30"><rect x="2" y="6" width="28" height="20" rx="2" fill="currentColor"/><path d="M3 8l13 10L29 8" fill="none" stroke="var(--m)" stroke-width="2"/></svg>',
  keypad:'<svg viewBox="0 0 32 32" width="30" height="30" fill="currentColor"><rect x="3" y="3" width="7" height="7"/><rect x="12.5" y="3" width="7" height="7"/><rect x="22" y="3" width="7" height="7"/><rect x="3" y="12.5" width="7" height="7"/><rect x="12.5" y="12.5" width="7" height="7"/><rect x="22" y="12.5" width="7" height="7"/><rect x="3" y="22" width="7" height="7"/><rect x="12.5" y="22" width="7" height="7"/><rect x="22" y="22" width="7" height="7"/></svg>'
};
// Vector logo markup and a helper for the on-screen function-key descriptors.
const LOGO='<svg viewBox="0 0 44 36" width="46" height="36"><g stroke="#fff" stroke-width="4" stroke-linecap="round"><path d="M7 5v26M16 5v26M25 5v26M34 5v26"/><path d="M2 27L39 9" stroke-width="3.5"/></g></svg>';
const k=(label,hot,action,cls)=>({label,hot,action,cls});
// Grey out a key whose feature is switched off. Pressing it, or its shortcut, explains why.
const gate=(f,key)=>!key||allows(f)?key:Object.assign({},key,{cls:'disabled',action:()=>toast(offMsg(f))});

/* ---------- actions ---------- */
// Change screens and repaint all UI regions after each state transition.
function go(s){
  if(S.reauth&&s==='sale'){S.reauth=false;S.signedInEmployee=null;S.commissionedAssociate=null;s='signOnId';toast('Sign on again: the PosSim session is no longer the cashier.');}
  const before=S.screen;S.screen=s;S.err='';if(before!==s)recordEvent('screen_transition',{from:before,to:s});render();}
function signedInName(){return S.signedInEmployee?S.signedInEmployee.name:'Not signed in';}
function signOnId(){const el=document.getElementById('signOnId'),id=el?el.value.trim():'';
  // Connected: the ID is the PosSim user name; PosSim checks it with the password.
  if(CONN()){if(!id){S.err='Key your PosSim user name.';return render();}recordEvent('sign_on_id_submitted',{employeeId:id,result:'sent_to_possim'});S.pendingEmployee={id,name:id};S.err='';return go('signOnPassword');}
  const employee=EMPLOYEES.find(x=>x.id===id);recordEvent('sign_on_id_submitted',{employeeId:id,result:employee?'recognized':'unrecognized'});if(!employee){recordEvent('sign_on_failed',{stage:'employee_id',reason:'invalid_employee_id'});S.err='Employee ID not recognized.';return render();}S.pendingEmployee=employee;S.err='';go('signOnPassword');}
async function signOnPossim(){
  const el=document.getElementById('signOnPassword'),pw=el?el.value:'',pending=S.pendingEmployee,gen=S;
  if(!pending)return go('signOnId');
  if(!pw){S.err='Key your password.';return render();}
  let me;
  try{me=await withBusy('PosSim','Signing on&hellip;',()=>PSA.login(pending.id,pw));}
  catch(e){if(stale(gen))return;recordEvent('sign_on_failed',{stage:'password',reason:e.status===401?'invalid_credentials':'possim_error',httpStatus:e.status});S.err=e.status===401?'PosSim did not accept that user name and password.':e.message;return render();}
  if(stale(gen))return;
  const role=String(me.role||'CASHIER').toLowerCase();
  S.signedInEmployee={id:String(me.employeeId),name:me.username,username:me.username,role,possim:true};S.pendingEmployee=null;
  recordEvent('sign_on_completed',{employeeId:String(me.employeeId),role});addLog('AUTH','Signed on to PosSim as '+me.username+' ('+role+').');
  if(PSE)PSE.resume();
  go('associateList');
}
function signOnPassword(){if(CONN())return signOnPossim();const el=document.getElementById('signOnPassword'),employee=S.pendingEmployee;if(!employee||!el||el.value!=='demo1234'){recordEvent('sign_on_failed',{stage:'password',reason:'invalid_password'});S.err='Password is not correct.';return render();}S.signedInEmployee=employee;S.pendingEmployee=null;recordEvent('sign_on_completed',{employeeId:employee.id});S.associateSel=Math.max(0,EMPLOYEES.findIndex(x=>x.id===employee.id));go('associateList');}
function signOnCancel(){recordEvent('sign_on_cancelled',{stage:S.screen});if(S.signedInEmployee&&S.signedInEmployee.possim&&PSA)possimSignOff();S.pendingEmployee=null;S.signedInEmployee=null;S.commissionedAssociate=null;S.err='';go('signOnId');}
function selectAssociate(index){if(index<0||index>=EMPLOYEES.length)return;S.associateSel=index;recordEvent('selection_changed',{field:'commissionedAssociate',before:null,after:EMPLOYEES[index].id,valueRedacted:false,editNumberForField:1});render();}
function confirmAssociate(){const associate=EMPLOYEES[S.associateSel];if(!associate)return;S.commissionedAssociate=associate;recordEvent('commissioned_associate_selected',{associateId:associate.id,associateName:associate.name});go('sale');}
function selectAssociateById(){const el=document.getElementById('associateId'),id=el?el.value.trim():'';const index=EMPLOYEES.findIndex(x=>x.id===id);if(index<0){S.err='Associate ID not found.';return render();}S.associateSel=index;return confirmAssociate();}
// Drop the local handle to a PosSim return. Does not call cancel (501) and does not change PosSim status.
function abandonPossimReturnLocally(){
  const px=S.px;S.px=null;
  return px;
}
function cancelTxn(){
  const openReturn=abandonPossimReturnLocally();
  const leftOpen=CONN()&&openReturn;
  S.rcptMethod=null;S.custChange=null;
  recordEvent('transaction_cancelled',{cartLineCount:S.cart.length,returnLineCount:S.cart.filter(l=>l.type==='return').length,possimReturnLeftOpen:!!leftOpen,possimReturnId:leftOpen?openReturn.returnId:null,possimReturnStatus:leftOpen?openReturn.status:null});
  if(window.PosEvents)window.PosEvents.finishReturnSession(leftOpen?'interrupted':'cancelled',leftOpen?'register_cleared_open_return_kept':'cashier_cancelled_transaction');
  if(leftOpen)addLog('API','Register transaction '+S.txn+' cleared. PosSim return '+openReturn.returnId+' remains '+openReturn.status+' and was not cancelled.');
  else addLog('POS','Transaction '+S.txn+' cancelled. Cart cleared.');
  S.cart=[];S.cust=null;S.custSales=null;S.tender=null;S.cardErr=false;S.pend=null;S.sale=null;S.picks=[];S.retKind='blind';S.ovr={};S.rcpt='';go('sale');
}
// Enter return mode and begin by looking up the customer.
function startReturn(){if(window.PosEvents)window.PosEvents.beginReturnSession(S.txn,'not-yet-selected');addLog('UI','Return Item pressed. Register mode set to RETURN.');addLog('POS','Return mode asks for a customer so purchase history can be checked.');S.from='sale';go('custSearch');}
// Leave return mode while preserving any return lines already in the cart.
function leaveReturn(){recordEvent('return_mode_exited',{returnLinesRemainInTransaction:S.cart.some(l=>l.type==='return')});addLog('POS','Returned to sale mode. Any return line stays in the transaction.');S.pend=null;go('sale');}
// Search the demo customer catalogue using the values entered on the form.
// PosSim search takes one text query, matched against the name, email and phone (or an exact customer number).
async function doSearchPossim(){
  const q=S.form,query=(q.phone||[q.first,q.last].filter(Boolean).join(' ')||q.custno||'').trim(),gen=S;
  const fields=Object.keys(q).filter(x=>q[x]);
  if(!query)return toast('Enter a phone number, a name or a customer number.');
  recordEvent('customer_search_submitted',{criteriaFields:fields,country:S.country});
  let rows;
  try{rows=await withBusy('PosSim','Searching customers&hellip;',()=>PSA.searchCustomers(query));}
  catch(e){if(stale(gen))return;addLog('API','Customer search failed: '+e.message);toast(e.message);return render();}
  if(stale(gen))return;
  S.found=rows.map(toPosCustomer);S.sel=0;
  recordEvent('customer_search_completed',{criteriaFields:fields,country:S.country,resultCount:S.found.length});
  addLog('API','PosSim customer search returned '+S.found.length+' record(s).');
  go('custList');
}
function doSearch(){
  saveForm();
  if(CONN())return doSearchPossim();
  const q=S.form,low=s=>String(s||'').toLowerCase();
  recordEvent('customer_search_submitted',{criteriaFields:Object.keys(q).filter(x=>q[x]),country:S.country});
  S.found=PosApi.searchCustomers(q,S.country);
  S.sel=0;
  const crit=Object.keys(q).filter(x=>q[x]).map(x=>x+'='+q[x]).join(', ')||'no criteria';
  recordEvent('customer_search_completed',{criteriaFields:Object.keys(q).filter(x=>q[x]),country:S.country,resultCount:S.found.length});
  addLog('DB','Customer search ('+crit+') returned '+S.found.length+' record(s).');
  go('custList');
}
// Open the selected customer profile and record the local lookup event.
function viewCust(){const c=S.found[S.sel];if(!c)return toast('Select a customer first.');recordEvent('customer_profile_viewed',{customerId:c.id,activityCount:c.activity.length});addLog('DB','Loaded profile '+c.id+' with '+c.activity.length+' activity event(s).');go('custProfile');}
// Attach a customer to this transaction and continue to proof-of-purchase.
// Connected: read the customer's purchases from PosSim, then attach as usual. A failed read only loses the shortcuts.
async function assignPossim(c){
  const gen=S;
  try{const rows=await withBusy('PosSim','Loading purchase history&hellip;',()=>PSA.customerPurchases(c.possimId));if(stale(gen))return;S.custSales=salesFromPurchases(rows,c.id);addLog('API','Loaded '+S.custSales.length+' receipt(s) for customer '+c.id+' from PosSim.');}
  catch(e){if(stale(gen))return;S.custSales=[];addLog('API','Purchase history for '+c.id+' could not be read: '+e.message);}
  attach(c);
}
function assign(c){if(!c)return toast('Select a customer first.');if(CONN())return assignPossim(c);attach(c);}
function returnEditable(){return S.px&&['IN_PROGRESS','READY_FOR_TENDER'].includes(S.px.status);}
function finishAttach(c){
  if(S.custChange){const back=S.custChange.back,prev=S.custChange.prev;S.custChange=null;S.cust=c;recordEvent('customer_attached',{customerId:c.id,replacedCustomerId:prev,changedDuringTransaction:true});addLog('POS','Customer changed to '+c.id+(prev?' (was '+prev+')':'')+'.');return go(back);}
  S.cust=c;recordEvent('customer_attached',{customerId:c.id});addLog('POS','Customer '+c.id+' attached to transaction '+S.txn+'.');go('retQuestion');}
// Attach the customer on the register. An open receipt return also records that person in PosSim.
async function attach(c){
  if(CONN()&&S.px&&S.px.basis==='BLIND'&&S.px.returningCustomerId!=null&&S.px.returningCustomerId!==c.possimId){
    addLog('RULE','PosSim keeps the customer from when this blind return was opened.');
    return showMsg('This blind return is already opened for another customer in PosSim. Finish or cancel it before attaching a different customer.');
  }
  if(CONN()&&S.px&&S.px.basis!=='BLIND'&&returnEditable()&&c.possimId!=null&&S.px.returningCustomerId!==c.possimId){
    try{
      const ret=await withBusy('PosSim','Attaching the customer in PosSim&hellip;',()=>PSA.associateCustomer(S.px.returnId,c.possimId));
      S.px.returningCustomerId=ret.returningCustomerId==null?null:ret.returningCustomerId;
      S.px.status=ret.status;
      addLog('API','PosSim return '+S.px.returnId+' now names returning customer '+c.id+'.');
    }catch(e){addLog('API','PosSim did not attach customer '+c.id+': '+e.message);return showMsg('PosSim did not attach that customer: '+e.message);}
  }
  finishAttach(c);
}
// Name the attached customer on a receipt return. Blind returns already stored the customer at open.
async function ensureReturningCustomer(){
  if(!CONN()||!S.px||S.px.basis==='BLIND'||!returnEditable())return;
  const id=S.cust&&S.cust.possimId!=null?S.cust.possimId:null;
  if((S.px.returningCustomerId==null?null:S.px.returningCustomerId)===id)return;
  const ret=await PSA.associateCustomer(S.px.returnId,id);
  S.px.returningCustomerId=ret.returningCustomerId==null?null:ret.returningCustomerId;
  S.px.status=ret.status;
  addLog('API',id==null?'PosSim return '+S.px.returnId+' has no returning customer.':'PosSim return '+S.px.returnId+' names returning customer '+S.cust.id+'.');
}
function rememberReturn(ret,extra){
  S.px=Object.assign({returnId:ret.returnId,status:ret.status,basis:ret.returnBasis||'RECEIPT',returningCustomerId:ret.returningCustomerId==null?null:ret.returningCustomerId},extra||{});
}
// Customer Options (F11): change or remove the customer on the current transaction.
function customerOptions(){
  const back=S.screen;
  show('customerOptions',{m:back==='sale'?'sale':'return',label:back==='sale'?'Sale':'Return',head:'Customer Options',sub:S.cust?'Customer: '+S.cust.first+' '+S.cust.last+' ('+S.cust.id+')':'No customer is attached.',items:S.cust?['Change Customer','Remove Customer']:['Attach Customer'],back:()=>go(back),ok:async i=>{
    if(i===1){
      if(CONN()&&S.px&&S.px.basis==='BLIND')return showMsg('The customer on a blind return is fixed in PosSim.');
      if(CONN()&&S.px&&S.px.basis!=='BLIND'&&returnEditable()&&S.px.returningCustomerId!=null){
        try{const ret=await withBusy('PosSim','Removing the customer in PosSim&hellip;',()=>PSA.associateCustomer(S.px.returnId,null));S.px.returningCustomerId=ret.returningCustomerId==null?null:ret.returningCustomerId;S.px.status=ret.status;}
        catch(e){return showMsg('PosSim did not remove the customer: '+e.message);}
      }
      const prev=S.cust.id;S.cust=null;recordEvent('customer_removed',{customerId:prev});addLog('POS','Customer '+prev+' removed from transaction '+S.txn+'.');return go(back);}
    S.custChange={back,prev:S.cust?S.cust.id:null};S.form={};go('custSearch');}});
}
// Create a sample customer from the current search fields.
function newCust(){
  const c={id:'C0104-'+String(30+S.txn).padStart(4,'0'),first:S.form.first||'Walk-in',last:S.form.last||'Guest',company:'',phone:S.form.phone||'',address:'',city:S.form.city||'',state:S.form.state||'',postal:S.form.postal||'',since:new Date().toLocaleDateString('en-US',{month:'2-digit',day:'2-digit',year:'numeric'}),history:[],activity:[],country:S.country};
  PosApi.addCustomer(c);recordEvent('customer_created',{customerId:c.id,country:S.country,createdFromReturnFlow:true});addLog('DB','New customer '+c.id+' created from the search fields.');assign(c);
}
// Resolve a scanned item, add a sale line, or continue the return checks.
function submitScan(){
  const el=document.getElementById('scanIn');if(!el)return;
  if(S.screen!=='sale'&&!allows('blindReturn')){S.err='Blind returns are not available when connected to PosSim. Press Find Receipt (F8) to return against the original sale.';return render();}
  const v=el.value.trim();
  // Connected blind returns are priced by PosSim from the catalogue SKU. The local sample price is not used.
  if(S.screen!=='sale'&&CONN())return startConnectedBlind(v);
  const it=PosApi.getItem(v);
  recordEvent('product_scan_submitted',{queryLength:v.length,screen:S.screen});
  if(!v){S.err='Enter or scan an item number first.';return render();}
  if(!it){recordEvent('product_lookup_completed',{result:'no_match',queryLength:v.length});S.err='Item "'+v+'" was not found. Try 1003, 1004 or 1005.';addLog('DB','Item lookup '+v+': no match.');return render();}
  recordEvent('product_lookup_completed',{result:'match',itemId:it.no,unitPrice:it.price});
  const method=entryMethod(v);S.scanKeys=[];S.scanSource=null;
  recordEvent(method==='scan'?'item_scan':'item_keyed',{itemId:it.no,quantity:1,unitPrice:it.price,entryMethod:method,lineType:S.screen==='sale'?'sale':'return',xstoreTable:'TRSL_SALE_LINEITM',poslogEntry:method});
  addLog('DB','Item lookup '+it.no+': '+it.name+' at '+plain(it.price)+'.');
  if(S.screen==='sale'){S.cart.push({type:'sale',no:it.no,name:it.name,price:it.price,qty:1,bought:it.price});recordEvent('sale_line_added',{itemId:it.no,quantity:1,unitPrice:it.price});const c=calc();addLog('POS','Sale line added: '+it.no+' x1. Running total '+money(c.total)+'.');return go('sale');}
  S.pend=it;S.retKind='blind';
  if(S.cust&&S.cust.history.indexOf(it.no)>-1){recordEvent('purchase_history_match',{itemId:it.no,customerId:S.cust.id});addLog('RULE','Item '+it.no+' found in purchase history of '+S.cust.id+'. No confirmation needed.');S.reasonIdx=0;return go('reason');}
  recordEvent('purchase_history_miss',{itemId:it.no,customerId:S.cust?S.cust.id:null,confirmationRequired:true});
  addLog('RULE','Item '+it.no+' not in purchase history of '+(S.cust?S.cust.id:'customer')+'. Policy allows the return after confirmation.');
  go('notInHistory');
}
// Start a blind return from a catalogue SKU. PosSim rejects an unknown SKU and sets the price.
function startConnectedBlind(sku){
  recordEvent('product_scan_submitted',{queryLength:sku.length,screen:S.screen});
  if(!sku){S.err='Enter or scan a product SKU first.';return render();}
  if(!S.cust||S.cust.possimId==null){S.err='Attach a PosSim customer before a blind return.';return render();}
  if(S.px&&S.px.basis==='RECEIPT'){S.err='This transaction already has a receipt return in PosSim. Finish or cancel it before a blind return.';return render();}
  S.pend={no:sku,name:sku,price:null,possim:true};S.retKind='blind';S.override=null;S.overrideApprover=null;S.reasonIdx=0;
  addLog('POS','Blind return SKU '+sku+'. PosSim will price it from the catalogue.');
  go('reason');
}
// Tell a scanner from typing: a scanner sends the whole code in a fast burst. The sample chips act as a scanner.
function entryMethod(v){
  if(S.scanSource==='scanner')return 'scan';
  const t=S.scanKeys;
  if(t.length>=3&&t.length>=v.length-1){const avg=(t[t.length-1]-t[0])/(t.length-1);if(avg<35)return 'scan';}
  return 'keyed';
}
// Normalize receipt identifiers and calculate available quantities and receipt totals.
const normRc=s=>String(s||'').toUpperCase().replace(/[^A-Z0-9]/g,'').replace(/^R/,'');
const cartQty=(no,i)=>S.cart.filter(l=>l.type==='return'&&l.ref===no&&l.lineIdx===i).reduce((a,l)=>a+l.qty,0);
// Remaining units come from PosSim refundableQuantity when known. Without that data, nothing is offered.
const eligible=(sale,i)=>{const l=sale.lines[i];if(l.refundable==null&&l.returned==null)return 0;const left=l.refundable!=null?Number(l.refundable):Math.max(0,l.qty-l.returned);return Math.max(0,left-cartQty(sale.no,i));};
// Calculate an original receipt total and format its simulated purchase date.
const saleTotal=s=>r2(s.lines.reduce((a,l)=>a+l.paid*l.qty,0));
const saleDate=s=>{if(s.businessDate){const [y,m,d]=s.businessDate.split('-');return m+'/'+d+'/'+y;}return new Date(Date.now()-s.daysAgo*864e5).toLocaleDateString('en-US',{month:'2-digit',day:'2-digit',year:'numeric'});};
const mdY=v=>{const p=String(v||'').split(/\D+/).filter(Boolean);return p.length===3?p[0].padStart(2,'0')+'/'+p[1].padStart(2,'0')+'/'+p[2]:'';};
// Build and save customer search fields, including country-specific state options.
function custFormHTML(){
  const C=COUNTRIES[S.country];
  return FIELDS.map(([f,l])=>{
    const lab=f==='state'?C.stateLabel:f==='postal'?C.postalLabel:l;
    let inp;
    if(f==='state'&&C.states){inp='<select id="f_state"><option value=""></option>'+C.states.map(([cd,nm])=>'<option value="'+cd+'"'+(S.form.state===cd?' selected':'')+'>'+cd+' - '+nm+'</option>').join('')+'</select>';}
    else{inp='<input id="f_'+f+'" value="'+esc(S.form[f]||'')+'" autocomplete="off"'+(f==='last'?' data-af="1"':'')+'>';}
    return '<label class="frow"><span>'+lab+'</span>'+inp+'</label>';
  }).join('')+'<div class="ctry">'+C.label+'</div>';
}
// Copy visible customer form values into transaction state before navigation.
function saveForm(){FIELDS.forEach(([f])=>{const el=document.getElementById('f_'+f);if(el)S.form[f]=el.value.trim();});}
// Open the country selector without losing the current customer search.
function openCountry(){saveForm();S.cIdx=Math.max(0,Object.keys(COUNTRIES).indexOf(S.country));go('country');}
// Apply the selected country and clear incompatible region/postal values.
function setCountry(){
  const code=Object.keys(COUNTRIES)[S.cIdx];
  if(code!==S.country){const before=S.country;S.country=code;S.form.state='';S.form.postal='';recordEvent('customer_search_country_changed',{before:before,after:code});addLog('UI','Country changed to '+COUNTRIES[code].name+'. '+COUNTRIES[code].stateLabel+' and '+COUNTRIES[code].postalLabel+' fields updated.');}
  go('custSearch');
}
// Blind returns only offer Store Credit in Connected mode. Backend still rejects other tenders.
function tenderOptions(){
  if(CONN()&&S.px&&S.px.basis==='BLIND'){
    const i=TENDERS.indexOf('Store Credit');
    return i<0?[]:[{name:'Store Credit',index:i}];
  }
  return TENDERS.map((name,index)=>({name,index}));
}
// Preselect the original tender when all return lines share the same one.
function defaultTender(){
  if(CONN()&&S.px&&S.px.basis==='BLIND')return Math.max(0,TENDERS.indexOf('Store Credit'));
  const t=[...new Set(S.cart.filter(l=>l.type==='return'&&l.tender).map(l=>l.tender))];
  const i=t.length===1?TENDERS.indexOf(t[0]==='Card'?'Original Card':t[0]):-1;
  return i>-1?i:0;
}
// Capture receipt, ticket, card, serial, and gift-receipt lookup values.
function saveRi(){const g=id=>{const el=document.getElementById('ri_'+id);return el?el.value.trim():'';};S.ri={gift:g('gift')||'No',barcode:g('barcode'),ticket:g('ticket'),date:g('date'),store:g('store'),reg:g('reg'),card:g('card'),serial:g('serial')};}
// Store a message and the screen the user should return to after reading it.
function showMsg(t,back){S.msg=t;S.msgBack=back||'receiptFind';go('returnMsg');}
// Reset receipt lookup fields and display the original-sale search screen.
function openFind(){S.ri={gift:'No'};S.sale=null;S.pickSel=[];S.multi=[];go('receiptFind');}
// Find the original receipt through the data adapter and apply return-window rules.
function lookupSale(){
  saveRi();const r=S.ri;
  if(!allows('cardSerialLookup')){r.card='';r.serial='';}
  const lookupMethod=r.barcode?'transaction_barcode':([r.ticket,r.date,r.store,r.reg].some(Boolean)?'ticket_details':(r.card?'payment_card':'serial_number'));
  recordEvent('sale_lookup_submitted',{lookupMethod,fieldsPresent:Object.keys(r).filter(k=>r[k]&&k!=='gift')});
  if(CONN())return lookupSalePossim(r,lookupMethod);
  afterLookup(PosApi.searchSales(r),lookupMethod);
}
// PosSim finds sales by receipt number. Remaining qty is the original purchaser's refundableQuantity,
// not the returning customer's purchases (they can differ).
async function lookupSalePossim(r,lookupMethod){
  const ticket=[r.ticket,r.date,r.store,r.reg],gen=S;
  if(!r.barcode&&ticket.some(Boolean)&&!ticket.every(Boolean))return afterLookup({error:'partial-ticket'},lookupMethod);
  const receipt=(r.barcode||r.ticket||'').trim();
  if(!receipt)return afterLookup({error:'missing-criteria'},lookupMethod);
  let rows;
  try{rows=await withBusy('PosSim','Looking up receipt '+esc(receipt)+'&hellip;',()=>PSA.findSales(receipt));}
  catch(e){if(stale(gen))return;addLog('API','Receipt lookup failed: '+e.message);return showMsg(e.status===409?e.message:'PosSim could not look up the receipt: '+e.message);}
  if(stale(gen))return;
  const digits=v=>String(v||'').replace(/\D/g,'').replace(/^0+/,'');
  if(!r.barcode)rows=rows.filter(t=>digits(t.storeId)===digits(r.store)&&digits(t.registerId)===digits(r.reg)&&saleDate({businessDate:t.businessDate})===mdY(r.date));
  const purchaserCache=new Map();
  const sales=[];
  for(const t of rows){
    let known=null;
    const purchaserId=t.customerId==null?null:t.customerId;
    if(purchaserId!=null){
      if(S.cust&&S.cust.possimId===purchaserId)known=(S.custSales||[]).find(s=>s.id===t.transactionId)||null;
      if(!known){
        let purchaserSales=purchaserCache.get(purchaserId);
        if(!purchaserSales){
          try{
            const purchases=await PSA.customerPurchases(purchaserId);
            if(stale(gen))return;
            purchaserSales=salesFromPurchases(purchases,String(purchaserId));
            purchaserCache.set(purchaserId,purchaserSales);
            if(S.cust&&S.cust.possimId===purchaserId)S.custSales=purchaserSales;
          }catch(err){addLog('API','Original purchaser purchase history failed: '+err.message);purchaserSales=[];purchaserCache.set(purchaserId,purchaserSales);}
        }
        known=purchaserSales.find(s=>s.id===t.transactionId)||null;
      }
    }
    const sale=toPosSale(t,purchaserId!=null?String(purchaserId):(S.cust?S.cust.id:null));
    sale.purchaserId=purchaserId;
    sale.lines=(t.items||[]).map(l=>{
      const k=known&&known.lines.find(x=>x.lineId===l.lineId);
      return {no:l.sku,lineId:l.lineId,name:l.description,qty:Number(l.quantity),paid:Number(l.actualUnitPrice),
        refundable:k?k.refundable:null,returned:k?k.returned:null};
    });
    sales.push(sale);
  }
  afterLookup({method:(r.barcode?'receipt number ':'ticket ')+receipt+' in PosSim',sales},lookupMethod);
}
// Apply the lookup result: errors, no match, mismatches, fully returned receipts and the return window.
function afterLookup(result,lookupMethod){
  if(result.error==='partial-ticket'){recordEvent('sale_lookup_rejected',{lookupMethod,reason:'partial_ticket_details'});S.err='Enter all four original ticket fields: ticket ID, date, store and register.';return render();}
  if(result.error==='invalid-card'){recordEvent('sale_lookup_rejected',{lookupMethod,reason:'invalid_card_lookup_input'});S.err='Enter at least the last four digits of the card.';return render();}
  if(result.error==='missing-criteria'){recordEvent('sale_lookup_rejected',{lookupMethod,reason:'missing_lookup_criteria'});S.err=allows('cardSerialLookup')?'Enter a transaction barcode, the original ticket details, a credit card number or a serial number.':'Enter a transaction barcode or the original ticket details.';return render();}
  const how=result.method,hits=result.sales;
  const sale=hits.find(x=>x.lines.some((l,i)=>eligible(x,i)>0))||hits[0];
  if(!sale){recordEvent('sale_lookup_completed',{lookupMethod,result:'no_match'});addLog('DB','Original sale lookup by '+how+': no match.');return showMsg('No matching transaction was found for the information entered.');}
  recordEvent('sale_lookup_completed',{lookupMethod,result:'match',receiptId:sale.no,receiptAgeDays:sale.daysAgo,eligibleLineCount:sale.lines.filter((l,i)=>eligible(sale,i)>0).length});
  addLog('DB','Original sale lookup by '+how+': found receipt '+sale.no+', '+sale.lines.length+' line(s)'+(sale.tender?', paid by '+sale.tender:'')+', '+sale.daysAgo+' day(s) old.');
  if(S.cust&&sale.cust&&sale.cust!==S.cust.id){recordEvent('receipt_customer_mismatch',{receiptId:sale.no,attachedCustomerId:S.cust.id});addLog('RULE','Receipt '+sale.no+' belongs to customer '+sale.cust+', not '+S.cust.id+'. Noted for review.');}
  if(CONN()&&sale.lines.some(l=>l.refundable==null)){recordEvent('receipt_return_blocked',{receiptId:sale.no,reason:'refundable_quantity_unknown'});addLog('RULE','Receipt '+sale.no+' has no PosSim refundable quantities from the original purchaser\'s purchases.');return showMsg('PosSim could not load remaining quantities for receipt '+sale.no+' from the original purchaser\'s purchase history. The returning customer does not need to be the purchaser; look up the receipt again or check that the sale has a purchaser on file.');}
  // PosSim keeps one return per original sale, so connected mode takes one receipt per transaction.
  const otherRef=S.cart.find(l=>l.type==='return'&&l.ref&&l.ref!==sale.no);
  if(otherRef&&!allows('multiReceipt')){addLog('RULE','Receipt '+sale.no+' not added: transaction already has items from receipt '+otherRef.ref+'.');return showMsg('This transaction already has items from receipt '+otherRef.ref+'. Only one receipt can be returned per transaction when connected to PosSim. Finish this return first.','retScan');}
  if(sale.lines.every((l,i)=>eligible(sale,i)===0)){recordEvent('receipt_return_blocked',{receiptId:sale.no,reason:'all_lines_already_returned'});addLog('RULE','Receipt '+sale.no+' has nothing left to return. Blocked.');return showMsg('Everything on receipt '+sale.no+(CONN()?' has already been returned, or is on a return held for a manager in PosSim.':' has already been returned.'));}
  S.sale=sale;
  // PosSim has no return window, and the PIN check is a local stand-in, so connected mode skips it.
  if(CONN()&&sale.daysAgo>WINDOW)addLog('RULE','Receipt '+sale.no+' is '+sale.daysAgo+' days old. PosSim has no return window, so no override is asked for.');
  else if(sale.daysAgo>WINDOW&&!S.ovr[sale.no]){recordEvent('return_window_override_requested',{receiptId:sale.no,receiptAgeDays:sale.daysAgo,windowDays:WINDOW});addLog('RULE','Receipt '+sale.no+' is '+sale.daysAgo+' days old. Return window is '+WINDOW+' days. Manager override required.');return go('managerOverride');}
  startPicks();
}
// Prepare selected receipt lines and request quantities when multiple units remain.
function startPicks(){S.retKind='receipt';S.pickSel=[];S.multi=[];S.picks=[];go('receiptPick');}
// Validate the demo manager PIN before allowing an out-of-window return.
function checkPin(){
  const el=document.getElementById('mgrPin');
  if(el&&el.value.trim()==='1234'){recordEvent('return_window_override_result',{receiptId:S.sale.no,result:'approved',verification:'demo_pin'});S.ovr[S.sale.no]=true;addLog('AUTH','Manager PIN accepted. Window override granted for receipt '+S.sale.no+'.');return startPicks();}
  recordEvent('return_window_override_result',{receiptId:S.sale.no,result:'rejected',verification:'demo_pin'});S.err='PIN not accepted. Try again.';addLog('AUTH','Manager PIN rejected.');render();
}
// Toggle a returnable receipt line in the selection list.
function togglePick(i){
  const e=eligible(S.sale,i);if(e===0)return toast('That item has already been returned.');
  const at=S.pickSel.indexOf(i),selected=at<0;if(at>-1)S.pickSel.splice(at,1);else S.pickSel.push(i);recordEvent('receipt_item_selection_changed',{receiptId:S.sale.no,itemId:S.sale.lines[i].no,selected});render();
}
// Select a receipt line by item number instead of clicking its row.
function pickByScan(){
  const el=document.getElementById('scanIn'),v=el?el.value.trim():'';
  if(!v){S.err='Select an item from the list or enter an item ID.';return render();}
  const i=S.sale.lines.findIndex(l=>String(l.no)===v);
  if(i<0){S.err='Item '+v+' is not on this sale.';return render();}
  if(eligible(S.sale,i)===0){S.err='Item '+v+' has already been returned.';return render();}
  if(S.pickSel.indexOf(i)<0)S.pickSel.push(i);
  recordEvent('receipt_item_selected_by_id',{receiptId:S.sale.no,itemId:S.sale.lines[i].no});addLog('POS','Item '+v+' selected from receipt '+S.sale.no+' by ID.');render();
}
// Copy eligible quantities for selected lines and request explicit counts if needed.
function beginPicks(ix,ask){
  const s=S.sale;S.picks=s.lines.map(()=>0);ix.forEach(i=>{S.picks[i]=eligible(s,i);});
  S.multi=ask?ix.filter(i=>S.picks[i]>1):[];
  if(S.multi.length)return go('receiptQty');
  logPicks();
}
// Record the selected receipt quantity in the activity feed and move to reason entry.
function logPicks(){recordEvent('receipt_return_quantities_confirmed',{receiptId:S.sale.no,items:S.sale.lines.map((line,i)=>({itemId:line.no,quantity:S.picks[i]})).filter(item=>item.quantity>0),totalQuantity:S.picks.reduce((a,b)=>a+b,0)});addLog('POS','Selected '+S.picks.reduce((a,b)=>a+b,0)+' unit(s) from receipt '+S.sale.no+'.');S.reasonIdx=0;go('reason');}
// Return only the receipt lines the employee selected.
function returnSelected(){if(!S.pickSel.length)return toast('Select an item from the list first.');recordEvent('receipt_return_selection_mode',{mode:'selected_lines',selectedLineCount:S.pickSel.length});beginPicks(S.pickSel.slice().sort((a,b)=>a-b),true);}
// Select all receipt lines that still have units available to return.
function returnAll(){const s=S.sale,ix=[];s.lines.forEach((l,i)=>{if(eligible(s,i)>0)ix.push(i);});recordEvent('receipt_return_selection_mode',{mode:'all_eligible_lines',selectedLineCount:ix.length});beginPicks(ix,false);}
// Exit the receipt-selection subflow and return to the register scan screen.
function exitSaleReturn(){S.sale=null;S.pickSel=[];S.multi=[];leaveReturn();}
// Validate requested quantities for each selected receipt line.
function confirmQty(){
  const s=S.sale,vals={};
  for(const i of S.multi){const el=document.getElementById('rq_'+i),v=el?Math.floor(Number(el.value)||0):0;if(v<1||v>eligible(s,i)){recordEvent('receipt_quantity_validation_failed',{receiptId:s.no,itemId:s.lines[i].no,requestedQuantity:v,maximumEligible:eligible(s,i)});S.err='Enter a quantity from 1 to '+eligible(s,i)+' for each item.';return render();}vals[i]=v;}
  S.multi.forEach(i=>{const before=eligible(s,i),after=vals[i],l=s.lines[i];if(after!==before)recordEvent('quantity_change',{itemId:l.no,lineType:'return',receiptId:s.no,beforeQuantity:before,afterQuantity:after,direction:after<before?'reduced':'increased',unitPrice:l.paid,originalAmount:r2(l.paid*before),finalAmount:r2(l.paid*after),xstoreTable:'TRSL_SALE_LINEITM'});S.picks[i]=after;});
  logPicks();
}
// Add the chosen original-sale items to the cart at their original paid prices.
// Connected: open the PosSim return for this sale once, then add or grow one PosSim item per line.
// The cart takes PosSim's unit price and item id. A line PosSim refuses is not added.
async function addReceiptLinesPossim(){
  if(S.returnWrite)return;
  S.returnWrite=true;
  const sale=S.sale,gen=S,picks=S.picks.slice(),reason=S.reason,comment=S.comment,condition=S.condition;
  const done=()=>{S.reason='';S.comment='';S.condition=null;S.picks=[];S.sale=null;S.pickSel=[];S.multi=[];};
  let failure=null;
  try{
  await withBusy('PosSim','Adding the return to PosSim&hellip;',async()=>{
    try{
      if(S.px&&S.px.basis==='BLIND')throw new Error('This transaction already has a blind return in PosSim. Finish or cancel it before returning a receipt.');
      if(S.px&&S.px.basis==='RECEIPT'&&S.px.saleId!==sale.id)throw new Error('This transaction already has a return for another receipt. Finish it first.');
      if(!S.px||S.px.saleId!==sale.id){const ret=await PSA.createReturn(sale.id);if(stale(gen))return;rememberReturn(ret,{saleId:sale.id,sale});recordEvent('possim_return_opened',{returnId:ret.returnId,receiptId:sale.no});addLog('API','PosSim return '+ret.returnId+' opened for receipt '+sale.no+'.');}
      await ensureReturningCustomer();if(stale(gen))return;
      for(let i=0;i<picks.length;i++){
        const q=picks[i];if(!(q>0))continue;
        const l=sale.lines[i],have=S.cart.find(x=>x.type==='return'&&x.px&&x.ref===sale.no&&x.lineIdx===i);
        if(have){const item=await PSA.updateItem(S.px.returnId,have.px,{quantity:have.qty+q});if(stale(gen))return;have.qty=Number(item.quantity);have.price=Number(item.actualUnitPrice);addLog('API','PosSim item '+have.px+' quantity now '+have.qty+'.');continue;}
        const item=await PSA.addItem(S.px.returnId,{originalSaleLineId:l.lineId,quantity:q,reasonCode:reason,condition});if(stale(gen))return;
        const price=Number(item.actualUnitPrice);S.px.status='READY_FOR_TENDER';
        S.cart.push({type:'return',no:l.no,name:l.name,price,qty:Number(item.quantity),reason,comment,condition,kind:'receipt',ref:sale.no,lineIdx:i,tender:sale.tender,bought:l.paid,px:item.returnItemId});
        recordEvent('return_line_added',{itemId:l.no,quantity:q,unitRefundPrice:price,priceSource:'possim_original_sale',receiptId:sale.no,condition,possimReturnItemId:item.returnItemId});
        addLog('API','Return line added in PosSim: '+l.no+' x'+q+' at '+money(-price)+' (refund '+plain(Number(item.lineRefundAmount))+').');
      }
    }catch(e){failure=e;}
  });
  }finally{S.returnWrite=false;}
  if(stale(gen))return;
  done();
  if(failure){addLog('API','PosSim refused a return line: '+failure.message);return showMsg('PosSim did not accept the return line: '+failure.message,'retScan');}
  addLog('POS','Running total '+money(calc().total)+'.');go('retScan');
}
function addReceiptLines(){
  if(CONN())return addReceiptLinesPossim();
  const sale=S.sale;
  S.picks.forEach((q,i)=>{if(q>0){const l=sale.lines[i];S.cart.push({type:'return',no:l.no,name:l.name,price:l.paid,qty:q,reason:S.reason,comment:S.comment,condition:S.condition,kind:'receipt',ref:sale.no,lineIdx:i,tender:sale.tender,bought:l.paid});recordEvent('return_line_added',{itemId:l.no,quantity:q,unitRefundPrice:l.paid,priceSource:'original_sale',receiptId:sale.no,condition:S.condition});addLog('POS','Return line added: '+l.no+' x'+q+' at '+money(-l.paid)+' from receipt '+sale.no+'.');}});
  const c=calc();
  addLog('POS','Price taken from the original sale, so no price check. Running total '+money(c.total)+'.');
  S.reason='';S.comment='';S.condition=null;S.picks=[];S.sale=null;S.pickSel=[];S.multi=[];go('retScan');
}
// Move into reason selection and save the chosen reason/comment for the item.
function toReason(){S.reasonIdx=0;go('reason');}
// Save the selected reason code before prompting for an optional explanation.
// The items the current reason, condition and comment apply to: the picked receipt lines, or the blind return item.
function reasonItems(){return S.retKind==='receipt'&&S.sale?S.sale.lines.filter((l,i)=>S.picks[i]>0).map(l=>l.no):[S.pend?S.pend.no:null];}
function setReason(){S.reason=REASONS[S.reasonIdx][0];reasonItems().forEach(no=>recordEvent('return_reason_selected',{reasonCode:S.reason,itemId:no,returnPath:S.retKind}));addLog('POS','Reason code set: '+S.reason+'.');S.condIdx=0;go('itemCondition');}
// Save the condition of the returned item (new, opened, used, defective) before the comment.
function setCondition(){const c=ITEM_CONDITIONS[S.condIdx];S.condition=c[0];reasonItems().forEach(no=>recordEvent('item_condition_recorded',{itemId:no,condition:c[0],returnPath:S.retKind,receiptId:S.retKind==='receipt'&&S.sale?S.sale.no:null,source:'cashier_selection'}));addLog('POS','Item condition set: '+c[1]+'.');go('comment');}
// Save the employee's comment and route receipt returns or blind returns onward.
function setComment(){const el=document.getElementById('commentBox');S.comment=el?el.value.trim():'';reasonItems().forEach(no=>recordEvent('return_comment_saved',{itemId:no,provided:S.comment.length>0,characterCount:S.comment.length,commentTextCaptured:false}));addLog('POS',S.comment?'Comment saved ('+S.comment.length+' characters).':'No comment entered.');if(S.retKind==='receipt'){return addReceiptLines();}if(CONN())return addBlindLinePossim();recordEvent('price_lookup_completed',{itemId:S.pend.no,result:'sample_lowest_price',unitPrice:S.pend.price});addLog('DB','Lowest recorded price for '+S.pend.no+' is '+plain(S.pend.price)+'.');go('price');}
// Add one catalogue line to a blind return. The unit price comes back from PosSim.
async function addBlindLinePossim(){
  if(S.returnWrite)return;
  const sku=S.pend&&S.pend.no,reason=S.reason,comment=S.comment,condition=S.condition,gen=S;
  if(!sku)return;
  if(!S.cust||S.cust.possimId==null)return showMsg('Attach a PosSim customer before a blind return.','retScan');
  S.returnWrite=true;
  let failure=null,item=null;
  try{
    await withBusy('PosSim','Adding the blind return to PosSim&hellip;',async()=>{
      try{
        if(S.px&&S.px.basis==='RECEIPT')throw new Error('This transaction already has a receipt return in PosSim.');
        if(!S.px){const ret=await PSA.createBlindReturn(S.cust.possimId,WORKSTATION.storeId,WORKSTATION.registerId);if(stale(gen))return;rememberReturn(ret);recordEvent('possim_return_opened',{returnId:ret.returnId,returnBasis:'BLIND'});addLog('API','PosSim blind return '+ret.returnId+' opened for customer '+S.cust.id+'.');}
        const have=S.cart.find(x=>x.kind==='blind'&&x.px&&x.no===sku);
        if(have){item=await PSA.updateItem(S.px.returnId,have.px,{quantity:have.qty+1});if(stale(gen))return;have.qty=Number(item.quantity);have.price=Number(item.actualUnitPrice);addLog('API','PosSim item '+have.px+' quantity now '+have.qty+'.');return;}
        item=await PSA.addItem(S.px.returnId,{sku,quantity:1,reasonCode:reason,condition});
      }catch(e){failure=e;}
    });
  }finally{S.returnWrite=false;}
  if(stale(gen))return;
  S.reason='';S.comment='';S.condition=null;S.pend=null;S.override=null;S.overrideApprover=null;
  if(failure){addLog('API','PosSim refused the blind return line: '+failure.message);return showMsg('PosSim did not accept the blind return: '+failure.message,'retScan');}
  if(!item)return;
  const price=Number(item.actualUnitPrice),qty=Number(item.quantity);
  if(!S.cart.some(x=>x.px===item.returnItemId)){
    S.px.status='READY_FOR_TENDER';
    S.cart.push({type:'return',no:item.sku||sku,name:item.description||sku,price,qty,reason,comment,condition,kind:'blind',bought:price,px:item.returnItemId});
    recordEvent('item_keyed',{itemId:item.sku||sku,quantity:qty,unitPrice:price,entryMethod:'keyed',xstoreTable:'TRSL_SALE_LINEITM',poslogEntry:'keyed'});
    recordEvent('product_lookup_completed',{result:'match',itemId:item.sku||sku,unitPrice:price});
    recordEvent('return_line_added',{itemId:item.sku||sku,quantity:qty,unitRefundPrice:price,priceSource:'possim_catalogue',reasonCode:reason,returnPath:'blind',condition,possimReturnItemId:item.returnItemId});
    recordEvent('blind_return',{returnPath:'blind_return',itemId:item.sku||sku,customerId:S.cust.id,quantity:qty,reasonCode:reason,originalAmount:price,finalAmount:price,xstoreColumn:'TRSL_SALE_LINEITM.RETURN_TYPCODE',rtlogItemStatus:'R'});
  }
  addLog('API','Blind return line '+((item.sku)||sku)+' x'+qty+' at '+money(-price)+' ('+(item.priceSource||'catalogue')+').');
  addLog('POS','Running total '+money(calc().total)+'.');
  go('retScan');
}
// Validate and retain the sample per-item price override.
function applyOverride(){const el=document.getElementById('ovIn');const v=parseFloat(el&&el.value);if(!(v>0)){recordEvent('price_override_rejected',{itemId:S.pend.no,reason:'non_positive_price'});return toast('Enter a price above zero.');}requireMarkdownApproval({action:'return_price_override',itemId:S.pend.no,label:'Return item '+S.pend.no+' '+S.pend.name,boughtAmount:S.pend.price,newAmount:r2(v)},mgr=>commitOverride(r2(v),mgr),()=>go('priceOverride'));}
function commitOverride(v,mgr){const before=S.override!=null?S.override:S.pend.price;S.override=v;S.overrideApprover=mgr;recordEvent('price_override_applied',{itemId:S.pend.no,beforeUnitPrice:before,afterUnitPrice:S.override,changeAmount:r2(S.override-before),justificationCaptured:false});recordEvent('price_override',{itemId:S.pend.no,lineType:'return',quantity:1,reasonCode:null,originalAmount:before,finalAmount:S.override,changeAmount:r2(S.override-before),beforeUnitPrice:before,afterUnitPrice:S.override,boughtUnitPrice:S.pend.price,approvingUserId:mgr,xstoreTable:'TRSL_RETAIL_PRICE_MOD',rtlog:'TDISC'});addLog('POS','Price override applied: '+plain(S.override)+' per unit.');go('price');}
// Add a blind-return item to the cart using its sample or overridden price.
function addReturnLine(){
  const it=S.pend,p=S.override!=null?S.override:it.price;
  S.cart.push({type:'return',no:it.no,name:it.name,price:p,qty:1,reason:S.reason,comment:S.comment,condition:S.condition,kind:'blind',bought:it.price,approvedBy:S.overrideApprover||null});recordEvent('return_line_added',{itemId:it.no,quantity:1,unitRefundPrice:p,priceSource:S.override!=null?'price_override':'sample_price',reasonCode:S.reason,returnPath:'blind',condition:S.condition});recordEvent('blind_return',{returnPath:'blind_return',itemId:it.no,customerId:S.cust?S.cust.id:null,quantity:1,reasonCode:S.reason,originalAmount:it.price,finalAmount:p,receiptId:null,originalStoreId:null,originalWorkstationId:null,originalBusinessDate:null,originalTransSeq:null,xstoreColumn:'TRSL_SALE_LINEITM.RETURN_TYPCODE',rtlogItemStatus:'R'});
  const c=calc();
  addLog('POS','Return line added: '+it.no+' x1 at '+money(-p)+'. Tax '+money(r2(-p*0.08))+'. Running total '+money(c.total)+'.');
  S.pend=null;S.override=null;S.overrideApprover=null;S.reason='';S.comment='';S.condition=null;go('retScan');
}
// Begin tender selection, showing the simulated unavailable-card-terminal response.
function addTenders(){
  if(!S.cart.length)return;
  const hasRet=S.cart.some(l=>l.type==='return'),hasSale=S.cart.some(l=>l.type==='sale');
  // PosSim settles a refund on its own; it has no sales, so it cannot net a refund against new items.
  if(CONN()&&hasRet&&hasSale)return toast('Connected to PosSim: tender the return and the new sale as separate transactions.');
  recordEvent('tender_started',{returnLineCount:S.cart.filter(l=>l.type==='return').length,refundAmount:Math.abs(calc().total)});
  S.from=S.screen;S.tIdx=defaultTender();
  if(CONN()&&hasRet)return go('tenders');
  if(!S.cardErr){S.cardErr=true;recordEvent('tender_authorization_result',{tenderType:'card-terminal-check',result:'simulated_failure'});addLog('TENDER','Card terminal check failed. No payment processor is connected in this simulation.');return go('tenderError');}
  go('tenders');
}
// Route supported tender choices to cash or the simulated card error.
function pickTender(){
  recordEvent('tender_option_selected',{tenderType:tenderCode(TENDERS[S.tIdx])||'unknown'});
  if(CONN()&&S.px&&S.px.basis==='BLIND'&&tenderCode(TENDERS[S.tIdx])!=='STORE_CREDIT')return toast('A blind return can only be refunded as store credit.');
  // Connected refunds: PosSim takes all three tender types. Cash still confirms the amount on the keypad.
  if(CONN()&&S.cart.some(l=>l.type==='return')&&S.tIdx>0){S.tender={amount:Math.abs(calc().total),change:0};addLog('TENDER',TENDERS[S.tIdx]+' selected for the refund.');return settlePossim();}
  if(S.tIdx===0){S.cashFresh=true;addLog('TENDER','Cash selected.');return go('cash');}
  if(S.tIdx===1){recordEvent('tender_authorization_result',{tenderType:'ORIGINAL_CARD',result:'simulated_failure'});addLog('TENDER','Original Card selected. Card terminal check failed: no payment processor is connected in this simulation.');return go('tenderError');}
  toast(TENDERS[S.tIdx]+' is not wired up in this simulation. Choose Cash.');
}
// Validate the tender amount and calculate change or refund due.
function tenderCash(amount){
  const c=calc();amount=r2(amount);
  if(!(amount>0)){recordEvent('cash_tender_validation_failed',{reason:'amount_not_positive'});return toast('Enter an amount first.');}
  let change=0;
  if(c.total>0){if(amount<c.total-0.001){recordEvent('cash_tender_validation_failed',{reason:'amount_below_total',amountEntered:amount,totalDue:c.total});return toast('That is less than the amount due. Split tender is not part of this simulation.');}change=r2(amount-c.total);}
  else{amount=Math.abs(c.total);}
  if(c.total<0&&!CONN())checkRefundTender(TENDERS[S.tIdx]||'Cash');// PosSim's sale payload has no original tender to compare.
  S.tender={amount,change};recordEvent('cash_tender_amount_accepted',{amount:amount,change:change,refundAmount:c.total<0?Math.abs(c.total):0});
  addLog('TENDER',c.total>0?'Cash '+plain(amount)+' against '+money(c.total)+'. Change '+plain(change)+'.':'Cash refund of '+plain(amount)+' selected.');
  sendAtTender(c);
}
/* ---------- event batch and RETURNA evaluation at tender confirmation ---------- */
// The single JSON file sent at the tender-amount confirmation: transaction details and events,
// side by side in two sections (the events are not mixed into the transaction).
function buildPayload(c,batch,evaluate){
  const sess=window.PosEvents&&window.PosEvents.getActiveSession();
  return {schemaVersion:1,source:'fake-pos',sentAt:new Date().toISOString(),transactionId:S.txn,returnSessionId:sess?sess.id:null,
    batchId:batch.batchId,batchStartedAt:batch.startedAt,batchStartReason:batch.startReason,evaluate:evaluate,
    transaction:buildTransaction(c),eventCount:batch.eventCount,events:batch.events};
}
function buildTransaction(c){
  const line=l=>({itemId:l.no,itemName:l.name,quantity:l.qty,unitPrice:l.price,boughtUnitPrice:l.bought!=null?l.bought:null,manualDiscount:l.mdisc||0,priceApprovedBy:l.approvedBy||null});
  return {storeId:'104',registerId:'1',operatorId:S.signedInEmployee?S.signedInEmployee.id:null,commissionedAssociateId:S.commissionedAssociate?S.commissionedAssociate.id:null,trainingMode:S.training,
    customerId:S.cust?S.cust.id:null,
    returnLines:c.lines.filter(l=>l.type==='return').map(l=>Object.assign(line(l),{returnPath:l.kind==='receipt'?'receipt':'blind_return',receiptId:l.ref||null,originalLineIndex:l.lineIdx!=null?l.lineIdx:null,originalTenderType:l.tender||null,reasonCode:l.reason||null,condition:l.condition||null,commentProvided:!!l.comment,lineRefund:r2(-l.ext)})),
    saleLines:c.lines.filter(l=>l.type==='sale').map(l=>Object.assign(line(l),{promotionDiscount:l.disc||0,lineTotal:l.ext})),
    totals:{subtotal:c.subtotal,tax:c.tax,total:c.total,refundAmount:c.total<0?Math.abs(c.total):0},
    tender:{tenderType:tenderCode(TENDERS[S.tIdx]||'Cash'),resaTenderGroup:PosApi.getTenderGroup(TENDERS[S.tIdx]||'Cash'),amount:S.tender.amount,change:S.tender.change}};
}
// Send everything since boot (or the last send) and reset the count. A transaction with return lines
// then waits for RETURNA's answer before the refund can continue; a sale-only one goes straight on.
function sendAtTender(c){
  if(CONN()&&c.lines.some(l=>l.type==='return'))return settlePossim();
  const batch=window.PosEvents.takeBatch('tender_amount_confirmed');
  const hasReturn=c.lines.some(l=>l.type==='return');
  if(!hasReturn){const payload=buildPayload(c,batch,false);PosApi.sendTransactionPayload(payload);recordEvent('event_batch_sent',{batchId:batch.batchId,eventCount:batch.eventCount,evaluated:false});addLog('POS','Event batch sent ('+batch.eventCount+' events). No return to evaluate.');return go('receipt');}
  const payload=buildPayload(c,batch,true),info=payload.transaction,txn=S.txn;
  S.assess={batchId:batch.batchId,txn,status:'pending',startedAt:Date.now()};
  recordEvent('assessment_submitted',{batchId:batch.batchId,eventCount:batch.eventCount,returnLineCount:info.returnLines.length,refundAmount:info.totals.refundAmount});
  addLog('POS','Sent one JSON file to RETURNA (transaction details and '+batch.eventCount+' events). Waiting for the result.');
  render();
  PosApi.submitReturnForAssessment(payload).then(res=>{
    if(!S.assess||S.assess.batchId!==batch.batchId)return; // restarted while waiting
    const waited=Math.round((Date.now()-S.assess.startedAt)/100)/10;S.assess=null;
    recordEvent('assessment_completed',{batchId:batch.batchId,assessmentId:res.assessmentId,riskLevel:res.riskLevel,riskScore:res.riskScore,reasons:res.reasons,waitSeconds:waited});
    addLog('RULE','RETURNA result: '+res.riskLevel.toUpperCase()+' risk (score '+res.riskScore+').');
    if(res.riskLevel!=='high')return go('receipt');
    demoRiskReview(res,batch);
  });
}
/* ---------- connected settlement: PUT tender, POST complete, then follow PosSim's decision ---------- */
// PosSim decides on /complete from its own records (sale, customer and employee history). The register
// sends no scores and does not wait for event batches. HTTP 200 can still be a hold or a denial.
async function settlePossim(){
  if(S.returnWrite)return;
  S.returnWrite=true;
  const px=S.px,gen=S,tenderType=tenderCode(TENDERS[S.tIdx]||'Cash');
  try{
    if(!px){S.tender=null;return showMsg('No PosSim return is open for this transaction. Cancel it and start the return again.','retScan');}
    recordEvent('assessment_submitted',{backend:'possim',returnId:px.returnId,tenderType,refundAmount:Math.abs(calc().total)});
    addLog('API','Sending return '+px.returnId+' to PosSim: tender '+tenderType+', then complete.');
    let ret;
    try{ret=await withBusy('PosSim','Checking the refund with PosSim&hellip;<br>The refund continues when PosSim answers.',async()=>{
      // A return left PENDING_AUTHORIZATION by a failed attempt keeps its tender; only complete is retried.
      if(px.status!=='PENDING_AUTHORIZATION'){const t=await PSA.selectTender(px.returnId,tenderType);px.status=t.status;}
      return PSA.complete(px.returnId);});}
    catch(e){if(stale(gen))return;return settleFailed(e);}
    if(stale(gen))return;
    applyPossimOutcome(ret);
  }finally{S.returnWrite=false;}
}
// After an error, read the return again: the error may hide a hold or a decision already made.
async function settleFailed(e){
  const px=S.px,gen=S;
  addLog('API','PosSim refused or failed: '+(e.code?e.code+' ':'')+e.message);
  if(e.status===500)px.status='PENDING_AUTHORIZATION';
  let cur=null;
  try{cur=await withBusy('PosSim','Checking the return status&hellip;',()=>PSA.getReturn(px.returnId));}catch(err){}
  if(stale(gen))return;
  if(cur){px.status=cur.status;if(['COMPLETED','DENIED','PENDING_MANAGER'].includes(cur.status))return applyPossimOutcome(cur);}
  S.tender=null;S.cashFresh=true;
  if(cur)px.status=cur.status;
  recordEvent('assessment_failed',{backend:'possim',returnId:px.returnId,httpStatus:e.status,code:e.code,returnStatus:cur?cur.status:null});
  const detail=e.message||('HTTP '+e.status);
  if(e.code==='SCOPE_RESTRICTED')return showMsg('PosSim refused the refund ('+e.code+'): '+detail+'. A manager must clear the restriction or grant in PosSim before retrying.','tenders');
  if(e.status===500)return showMsg('PosSim could not finish checking the refund ('+(e.code||'error')+': '+detail+'). Choose the tender again to retry.','tenders');
  showMsg('PosSim did not complete the refund'+(e.code?' ('+e.code+')':'')+': '+detail,'tenders');
}
function applyPossimOutcome(ret){
  const px=S.px,d=ret.decision||{},why=d.governingReason||(ret.assessment&&ret.assessment.decision)||'';
  px.status=ret.status;
  recordEvent('assessment_completed',{backend:'possim',returnId:ret.returnId,returnStatus:ret.status,outcome:d.outcome||null,governingReason:d.governingReason||null,reasonCodes:d.reasonCodes||[],reviewPriority:d.reviewPriority||null,refundTotal:Number(ret.refundTotal)});
  addLog('RULE','PosSim: return '+ret.returnId+' is '+ret.status+(why?' ('+why+')':'')+'.');
  if(ret.status==='COMPLETED')return possimPaid(ret);
  if(ret.status==='DENIED')return possimDenied(ret,why);
  if(ret.status==='PENDING_MANAGER')return possimHold(ret,why);
  S.tender=null;S.cashFresh=true;
  showMsg('PosSim has not decided yet (status '+ret.status+'). Choose the tender again to retry.','tenders');
}
// Settled. The refund paid is PosSim's total, which the register shows from here on.
function possimPaid(ret){
  const total=Number(ret.refundTotal),c=calc();
  if(Math.abs(total-Math.abs(c.total))>0.004)addLog('RULE','PosSim settled '+plain(total)+'; the register showed '+plain(Math.abs(c.total))+'. Paying PosSim\'s amount.');
  S.tender={amount:total,change:0};
  addLog('TENDER','Refund of '+plain(total)+' settled by PosSim ('+(ret.tender?ret.tender.tenderType:tenderCode(TENDERS[S.tIdx]))+').');
  go('receipt');
}
// Denied: nothing is paid. The return lines leave the transaction; PosSim keeps the denied return.
function possimDenied(ret,why){
  const id=ret.returnId;
  addLog('RULE','PosSim denied return '+id+'. No refund is paid.');
  S.tender=null;cancelTxn();
  showMsg('PosSim denied this refund'+(why?' ('+why+')':'')+'. No money is paid, and the return has been removed from the transaction.','sale');
}
// Held for a manager: show the Risk Review screen with PosSim's result. A manager then signs in on the
// Manager Decision screen with their own PosSim account to approve or deny it.
function possimHold(ret,why){
  const id=ret.returnId,a=ret.assessment,d=ret.decision||{};
  const reasons=a&&Array.isArray(a.reasons)?a.reasons.filter(x=>Number(x.points)>0).map(x=>({text:riskText(x.code,x.detail),points:Number(x.points)})):
    (d.reasonCodes||[]).filter(c=>c===d.governingReason).map(c=>({text:riskText(c),points:null}));
  if(why==='BLIND_RETURN_REVIEW')reasons.unshift({text:riskText(why),points:null});
  openRiskReview({
    source:'PosSim',level:a?a.level:null,score:a?Number(a.score):null,reasons,priority:d.reviewPriority||null,
    cause:why==='BLIND_RETURN_REVIEW'
      ?'A blind return stays with a manager until it is approved or denied.'+(a?' The risk score is '+String(a.level).toLowerCase()+' ('+a.score+').':'')
      :(a?'The risk check rated this return '+String(a.level).toLowerCase()+' risk and is holding it for a manager.':'PosSim is holding this return for a manager: '+riskText(why)+'.'),
    refund:Number(ret.refundTotal),ref:'PosSim return '+id,userLabel:'PosSim manager user name',leaveLabel:'Leave on Hold',
    leave:()=>{recordEvent('high_risk_approval_result',{backend:'possim',returnId:id,result:'left_on_hold'});addLog('AUTH','Return '+id+' left on hold in PosSim. No refund paid.');S.review=null;S.tender=null;cancelTxn();showMsg('Return '+id+' stays on hold in PosSim. No refund was paid. A manager can approve or deny it later from the manager queue.','sale');},
    decide:async(decision,cred)=>{
      const gen=S;let res;
      // Events wait while the manager's credentials are on the session, so none is stored under the manager.
      if(PSE){await PSE.flushNow(1500);PSE.suspend();}
      try{res=await withBusy('PosSim','Sending the manager decision to PosSim&hellip;',()=>PSA.managerDecision(id,decision,cred.note||'Decided at register 1',{username:cred.user,password:cred.pw}));}
      catch(e){if(e.status===403)await checkSessionAfterManager();if(PSE&&!S.reauth)PSE.resume();if(stale(gen))return;
        recordEvent('high_risk_approval_result',{backend:'possim',returnId:id,decision,result:'rejected',httpStatus:e.status});
        S.review.err=e.status===401?'PosSim did not accept that manager user name and password.':e.status===403?cred.user+' is not a PosSim manager.':e.message;return render();}
      if(stale(gen))return;
      const by=res.managerReview&&res.managerReview.employeeUsername||cred.user;
      recordEvent('high_risk_approval_result',{backend:'possim',returnId:id,decision,result:decision==='APPROVE'?'approved':'denied',managerUsername:by});
      addLog('AUTH','Manager '+by+' chose '+decision+' for return '+id+' in PosSim.');
      await checkSessionAfterManager();
      if(PSE&&!S.reauth)PSE.resume();
      if(stale(gen))return;
      S.review=null;
      if(res.status==='DENIED'){S.px.status='DENIED';S.tender=null;cancelTxn();return showMsg('The manager denied this refund (signed in as '+by+'). No money is paid, and the return has been removed from the transaction.','sale');}
      applyPossimOutcome(res);
    }});
}
// Manager credentials go as HTTP Basic on this request only. Confirm the session cookie is still the cashier.
async function checkSessionAfterManager(){
  const emp=S.signedInEmployee;let me;
  try{me=await PSA.me();}
  catch(e){
    if(e.status===0){addLog('AUTH','Could not reach PosSim after the manager decision. The cashier stays signed in on this register.');return;}
    if(e.status===401){addLog('AUTH','The PosSim session expired after the manager decision. Sign on again as the cashier.');await PSA.logout().catch(()=>{});S.reauth=true;return;}
    if(e.status===403){addLog('AUTH','PosSim refused session check after the manager decision. The cashier stays signed in on this register.');return;}
    addLog('AUTH','Could not confirm the PosSim session after the manager decision ('+e.message+'). The cashier stays signed in on this register.');
    return;
  }
  if(emp&&String(me.employeeId)===String(emp.id))return;
  addLog('AUTH','The PosSim session no longer belongs to '+(emp?emp.name:'the cashier')+'. Signing out; sign on again after this transaction.');
  await PSA.logout().catch(()=>{});
  S.reauth=true;
}
/* ---------- risk review and manager decision (both modes) ---------- */
// Plain-language text for the risk rules and hold reasons PosSim can return, and the demo switch.
const RISK_TEXT={BLIND_RETURN_REVIEW:'Blind returns are reviewed by a manager',HIGH_VALUE:'Refund of $200 or more',SHORT_WINDOW_OPENED:'Opened or used item returned within 7 days of the sale',DAMAGED:'Item is damaged',WRONG_ITEM:'Reason given: wrong item',FREQUENT_RETURNS:'Customer has 3 or more returns in 90 days',REPEAT_SKU:'Customer returned this product before',NO_CUSTOMER:'No customer on the return',HIGH_RISK_CATEGORY:'Item is in a high-risk category',CASHIER_VELOCITY:'Many returns by this cashier today',INSUFFICIENT_HISTORY:'Too little refund history to compare amounts',AMOUNT_ANOMALY:'Refund is well above this customer\'s usual amount',AGENT_UNAVAILABLE:'The risk scorer did not answer',STOP_LOSS:'The refund limit for this customer or cashier would be exceeded',ROUTE_MANAGER_REVIEW:'The risk check asked for a manager',SCOPE_RESTRICTED:'This customer or cashier is restricted',BEHAVIOUR_HIGH_PRIORITY_REVIEW:'The return pattern needs a high-priority review',BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED:'The return pattern needs a manager',demo_switch_set_to_high:'The Demo RETURNA answer switch is set to High risk'};
const riskText=(code,detail)=>RISK_TEXT[code]||detail||String(code||'unknown reason').replace(/_/g,' ').toLowerCase();
// r: {source, level, score, reasons:[{text,points}], priority, cause, refund, ref, userLabel, leaveLabel, leave(), decide(decision,{user,pw,note})}
function openRiskReview(r){
  r.err='';r.user='';r.note='';
  r.items=S.cart.filter(l=>l.type==='return').map(l=>l.no+' '+l.name+' x'+l.qty+(l.ref?' (receipt '+l.ref+')':''));
  S.review=r;
  recordEvent('risk_review_shown',{source:r.source,riskLevel:r.level,riskScore:r.score,reasonCount:r.reasons.length,refundAmount:r.refund});
  addLog('RULE',(r.level?r.level.toUpperCase()+' risk'+(r.score!=null?' (score '+r.score+')':''):'Return held')+'. A manager must approve or deny the refund.');
  go('riskReview');
}
function riskReviewBody(r){
  const lv=(r.level||'').toLowerCase();
  const badge='<div class="rr-badge'+(lv?' lv-'+esc(lv):'')+'">'+(lv?esc(lv)+' risk':'Held')+(r.score!=null?'<small>Score '+r.score+' / 100</small>':'<small>No score</small>')+'</div>';
  const who=S.cust?esc((S.cust.first+' '+S.cust.last).trim()):'No customer';
  const rows=r.reasons.length?r.reasons.map(x=>'<div class="rr-r"><span>'+esc(x.text)+'</span><span>'+(x.points!=null?'+'+x.points:'')+'</span></div>').join(''):'<div class="rr-r"><span>No reasons were sent.</span><span></span></div>';
  return '<div class="rr"><div class="rr-top">'+badge+'<div class="rr-cause">'+esc(r.cause)+(r.priority==='HIGH'?'<b class="rr-pri">High priority</b>':'')+'<span>Refund '+plain(r.refund)+' &middot; '+who+' &middot; '+esc(r.ref)+'</span></div></div>'+
    '<div class="rr-h"><span>Why</span><span>Points</span></div>'+rows+
    '<div class="rr-items">'+r.items.map(esc).join('<br>')+'</div><div class="rr-foot">No refund is paid until a manager approves it.</div></div>';
}
function managerDecisionBody(r){
  const lv=(r.level||'').toLowerCase();
  return '<div class="md-sum">'+(lv?'<b class="rr-tag lv-'+esc(lv)+'">'+esc(lv)+' risk'+(r.score!=null?' &middot; '+r.score:'')+'</b>':'')+'Refund '+plain(r.refund)+' &middot; '+esc(r.ref)+'</div>'+
    '<label class="md-l" for="mgrUser">'+esc(r.userLabel)+'</label><input id="mgrUser" class="cbox md-in" autocomplete="off" data-af="1" value="'+esc(r.user)+'">'+
    '<label class="md-l" for="mgrPassword">Password</label><input id="mgrPassword" class="cbox md-in" type="password" autocomplete="off">'+
    '<label class="md-l" for="mgrComment">Note (optional)</label><input id="mgrComment" class="cbox md-in" autocomplete="off" maxlength="200" value="'+esc(r.note)+'">'+
    (r.err?'<div class="err2">'+esc(r.err)+'</div>':'');
}
function reviewDecide(decision){
  const r=S.review;if(!r||S.busy)return;
  const val=id=>(document.getElementById(id)||{}).value||'';
  r.user=val('mgrUser').trim();r.note=val('mgrComment').trim();const pw=val('mgrPassword');
  if(!r.user||!pw){r.err='Enter the manager '+(CONN()?'user name':'ID')+' and password.';return render();}
  r.err='';
  r.decide(decision,{user:r.user,pw,note:r.note});
}
// Demo mode: the local RETURNA stand-in rated the return high risk. Same two screens, local manager login.
function demoRiskReview(res,batch){
  const details={assessmentId:res.assessmentId,batchId:batch.batchId,riskScore:res.riskScore};
  openRiskReview({
    source:'RETURNA demo',level:res.riskLevel,score:res.riskScore,priority:null,
    reasons:(res.reasons||[]).map(c=>({text:riskText(c),points:null})),
    cause:'RETURNA rated this return '+res.riskLevel+' risk. A manager must approve before the refund is paid.',
    refund:Math.abs(calc().total),ref:'Transaction '+S.txn,userLabel:'Manager ID',leaveLabel:'Back to Tender',
    leave:()=>{recordEvent('high_risk_approval_result',Object.assign({},details,{result:'cancelled',managerId:null}));addLog('AUTH','High-risk approval cancelled. Back to tender.');S.review=null;S.tender=null;S.cashFresh=true;go('cash');},
    decide:(decision,cred)=>{
      const v=PosApi.verifyManager(cred.user,cred.pw);
      if(!v.ok){recordEvent('high_risk_approval_result',Object.assign({},details,{decision,result:'rejected',reason:v.reason,managerId:null}));S.review.err=v.reason==='not_a_manager'?'Employee '+cred.user+' is not a manager.':'ID or password not accepted.';return render();}
      const mgr=v.employee.id;S.review=null;
      recordEvent('high_risk_approval_result',Object.assign({},details,{decision,result:decision==='APPROVE'?'approved':'denied',managerId:mgr,noteProvided:!!cred.note}));
      addLog('AUTH','Manager '+mgr+' chose '+decision+' for the high-risk return.');
      if(decision==='APPROVE'){S.riskApprovedBy=mgr;return go('receipt');}
      S.tender=null;cancelTxn();showMsg('The manager denied this refund (manager ID '+mgr+'). No money is paid, and the return has been removed from the transaction.','sale');
    }});
}
function waitingHTML(){
  const b=S.busy||{title:'RETURNA',msg:'Evaluating the return&hellip;<br>The refund continues when RETURNA answers.'};
  return '<div class="ovl"><div class="ovl-box"><div class="mhead"><h2>'+b.title+'</h2><p>'+(S.busy?'Working':'Evaluating return')+'</p></div><div class="ovl-body ovl-wait"><div class="spin"></div><div class="ovl-msg">'+b.msg+'</div></div></div></div>';}
// Record a refund that goes back on a different tender group than the original receipt was paid with.
function checkRefundTender(refundTender){
  const refs=[...new Set(S.cart.filter(l=>l.type==='return'&&l.ref).map(l=>l.ref))];
  refs.forEach(ref=>{
    const sale=PosApi.findSaleByNumber(ref);if(!sale)return;
    const og=PosApi.getTenderGroup(sale.tender),rg=PosApi.getTenderGroup(refundTender);if(og===rg)return;
    const lines=S.cart.filter(l=>l.type==='return'&&l.ref===ref);
    recordEvent('refund_tender_differs_from_original',{returnPath:'receipt',receiptId:sale.no,originalStoreId:sale.store,originalWorkstationId:sale.reg,originalBusinessDate:isoDate(Date.now()-sale.daysAgo*864e5),originalTransSeq:sale.no,originalTenderType:sale.tender,originalResaTenderGroup:og,refundTenderType:tenderCode(refundTender),refundResaTenderGroup:rg,originalAmount:r2(lines.reduce((a,l)=>a+sale.lines[l.lineIdx].paid*l.qty,0)),finalAmount:r2(lines.reduce((a,l)=>a+l.price*l.qty-(l.mdisc||0),0)),rtlog:'TTEND'});
    addLog('RULE','Receipt '+sale.no+' was paid by '+sale.tender+' but the refund is going to '+refundTender+'. Recorded.');
  });
}
// Read the entered cash amount and pass it through tender validation.
function submitCash(){const el=document.getElementById('cashIn');tenderCash(parseFloat(el&&el.value));}
// Show the receipt method result and proceed to the simulated drawer screen.
function finishRcpt(method){
  S.rcptMethod=method;recordEvent('receipt_method_selected',{method:method});
  addLog('POS','Receipt '+(method==='email'?'queued by email.':'printed.'));
  if(S.training)addLog('TENDER','Training mode: the cash drawer stays closed.');else{recordEvent('cash_drawer_opened',{simulated:true});addLog('TENDER','Cash drawer opened.');}go('drawer');
}
// Cancel the transaction from the Cash Drawer screen, after the drawer has opened.
function cancelAfterDrawer(){
  show('cancelAfterDrawer',{kind:'confirm',m:'alert',label:'Sale Tender',head:'Cancel Transaction',lines:['The cash drawer is already open.','Cancel this transaction anyway?'],no:()=>go('drawer'),yes:()=>{
    const c=calc();
    recordEvent('transaction_cancel_after_drawer',{cartLineCount:c.lines.length,returnLineCount:c.lines.filter(l=>l.type==='return').length,originalAmount:Math.abs(c.total),finalAmount:0,afterDrawerOpen:!S.training,afterReceiptPrintAttempt:S.rcptMethod==='print',reasonCode:'CASHIER_CANCELLED',xstoreTransStatCode:'CANCEL',rtlog:'header_only_void_cancel'});
    addLog('POS','Transaction '+S.txn+' cancelled after the cash drawer opened.');
    S.tIdx=0;cancelTxn();}});
}
// Commit the transaction locally, update returned quantities, and reset the register.
function finish(){
  const c=calc();
  recordEvent('transaction_completed',{returnLineCount:c.lines.filter(l=>l.type==='return').length,refundAmount:Math.abs(Math.min(0,c.total)),tenderType:tenderCode(TENDERS[S.tIdx])||'UNKNOWN'});
  const refund=Math.abs(Math.min(0,c.total)),tenderType=TENDERS[S.tIdx]||'Cash';
  if(refund>0&&!S.training&&S.cust){
    const store='104',items=[...new Set(c.lines.filter(l=>l.type==='return').map(l=>l.no))];
    items.forEach(no=>{
      const split=PosApi.checkSplitReturn({customerId:S.cust.id,itemId:no,storeId:store,refundAmount:refund,transactionId:S.txn});
      if(split&&split.flagged){const ls=c.lines.filter(l=>l.type==='return'&&l.no===no);recordEvent('return_split_under_threshold',{itemId:no,customerId:S.cust.id,storeId:store,refundAmount:refund,managerApprovalThreshold:split.managerApprovalThreshold,underThreshold:split.underThreshold,splitIndex:split.splitIndex,splitWindowMinutes:split.splitWindowMinutes,relatedTransactionIds:split.relatedTransactionIds,combinedRefundAmount:split.combinedRefundAmount,originalAmount:r2(ls.reduce((a,l)=>a+(l.bought||l.price)*l.qty,0)),finalAmount:r2(ls.reduce((a,l)=>a+l.price*l.qty,0))});addLog('RULE','Customer '+S.cust.id+' has '+split.splitIndex+' refunds of item '+no+' within '+split.splitWindowMinutes+' minutes, each under '+plain(split.managerApprovalThreshold)+', adding up to '+plain(split.combinedRefundAmount)+'. Recorded.');}
      PosApi.recordRefund({customerId:S.cust.id,itemId:no,storeId:store,transactionId:S.txn,amount:refund});
    });
  }
  if(window.PosEvents)window.PosEvents.finishReturnSession('completed','drawer_closed_after_tender');
  S.last={tenderName:TENDERS[S.tIdx]||'Cash',txn:S.txn,cust:S.cust,c,tender:S.tender,cashier:S.signedInEmployee,associate:S.commissionedAssociate,date:new Date(),training:S.training};
  S.history.push({txn:S.txn,completedAt:Date.now(),total:c.total,tenderType,lines:c.lines,custId:S.cust?S.cust.id:null,training:S.training,voided:false});
  if(!S.training){if(tenderType==='Cash')PosApi.recordTillMovement(c.total<0?'refund':'sale',c.total,S.txn);c.lines.forEach(l=>{if(l.type==='return'&&l.ref)PosApi.recordReturnedLine(l.ref,l.lineIdx,l.qty);});}
  addLog('POS','Transaction '+S.txn+' committed ('+c.lines.length+' line(s)).');
  addLog('DB','Inventory and customer history updated.');
  S.riskApprovedBy=null;S.px=null;S.custSales=null;S.txn++;S.cart=[];S.cust=null;S.tender=null;S.cardErr=false;S.pend=null;S.cashFresh=true;S.sale=null;S.picks=[];S.retKind='blind';S.ovr={};S.rcpt='';
  toast('Transaction '+(S.txn-1)+' completed.');go('sale');
}

/* ---------- manager approval for markdowns over 25% ---------- */
// Ask a manager to log in when a price ends up more than 25% below the bought price.
// onApproved(managerId) runs only after a manager's ID and password are accepted; Cancel leaves the price as it was.
function requireMarkdownApproval(info,onApproved,onCancel){
  if(!PosApi.needsMarkdownApproval(info.boughtAmount,info.newAmount))return onApproved(null);
  const pct=Math.round((1-info.newAmount/info.boughtAmount)*1000)/10;
  recordEvent('markdown_approval_requested',{action:info.action,itemId:info.itemId,boughtAmount:info.boughtAmount,newAmount:info.newAmount,markdownPercent:pct,limitPercent:25});
  addLog('RULE','Markdown of '+pct+'% is over 25%. Manager approval required.');
  managerLogin({title:'Manager Approval',lines:[info.label,'Marked down '+pct+'% from '+plain(info.boughtAmount)+' to '+plain(info.newAmount)+'.','Markdowns over 25% need a manager.'],
    resultEvent:'markdown_approval_result',resultDetails:{action:info.action,itemId:info.itemId},approvedLog:'Markdown approved by manager ',cancelLog:'Manager approval cancelled. Price left unchanged.'},onApproved,onCancel);
}
// Show the Security manager login over the whole register. Only a manager's ID and password close it with approval.
function managerLogin(o,onApproved,onCancel){
  S.approval={title:o.title,lines:o.lines,err:'',
    login:()=>{const id=(document.getElementById('apId')||{}).value||'',pw=(document.getElementById('apPw')||{}).value||'';const r=PosApi.verifyManager(id.trim(),pw);
      if(!r.ok){recordEvent(o.resultEvent,Object.assign({},o.resultDetails,{result:'rejected',reason:r.reason,managerId:null}));S.approval.err=r.reason==='not_a_manager'?'Employee '+id.trim()+' is not a manager.':'ID or password not accepted.';return render();}
      recordEvent(o.resultEvent,Object.assign({},o.resultDetails,{result:'approved',managerId:r.employee.id}));addLog('AUTH',o.approvedLog+r.employee.id+'.');S.approval=null;onApproved(r.employee.id);},
    cancel:()=>{recordEvent(o.resultEvent,Object.assign({},o.resultDetails,{result:'cancelled',managerId:null}));addLog('AUTH',o.cancelLog);S.approval=null;onCancel();}};
  render();
}
function approvalHTML(){
  const a=S.approval,KEY=(key,cls)=>{const id=KEYS.push(key)-1;return '<button type="button" class="k pk '+cls+'" data-kid="'+id+'"><span>'+esc(key.label)+'</span><span class="kh">'+key.hot+'</span></button>';};
  return '<div class="ovl"><div class="ovl-box"><div class="mhead"><h2>Security</h2><p>'+esc(a.title)+'</p></div><div class="ovl-body"><div class="ovl-msg">'+a.lines.map(esc).join('<br>')+'</div><label for="apId">'+esc(a.userLabel||'Manager ID')+'</label><input id="apId" class="cbox" autocomplete="off" data-af="1"><label for="apPw">Password</label><input id="apPw" class="cbox" type="password" autocomplete="off">'+(a.wait?'<div class="ovl-msg">Sending the decision to PosSim&hellip;</div>':'')+(a.err?'<div class="err2">'+esc(a.err)+'</div>':'')+'</div><div class="pkeys">'+KEY(k('Cancel','Esc',a.cancel),'')+(a.deny?KEY(k('Deny','F3',a.deny),''):'')+KEY(k(a.deny?'Approve':'Login','Enter',a.login),'')+'</div></div></div>';
}

/* ---------- change item (F4) ---------- */
const lineLabel=(l,i)=>(i+1)+'. '+(l.type==='return'?'Return ':'Sale ')+l.no+' '+l.name+' x'+l.qty+' @ '+plain(l.price);
// Largest quantity a line can take: a receipt return is capped by what is left on the receipt.
function maxQty(l){if(l.type==='return'&&l.ref){const sale=findSale(l.ref);return sale?l.qty+eligible(sale,l.lineIdx):l.qty;}return 99;}
// Send one return-line change to PosSim; change the cart only when PosSim accepted it.
async function possimLineChange(msg,call,apply){
  const gen=S;let res;
  try{res=await withBusy('PosSim',msg,call);}
  catch(e){if(stale(gen))return;addLog('API','PosSim refused the change: '+e.message);return showMsg('PosSim did not accept the change: '+e.message,'retScan');}
  if(stale(gen))return;
  apply(res);go('retScan');
}
function changeItem(){
  if(!S.cart.length)return;
  show('changeItemSelect',{head:'Change Item',sub:'Select the item to change.',items:S.cart.map(lineLabel),idx:Math.max(0,S.chg<S.cart.length?S.chg:0),back:()=>go('retScan'),ok:i=>{S.chg=i;chgMenu();}});
}
function chgMenu(){
  const l=S.cart[S.chg];
  const noPrice=l.type==='return'&&!allows('priceOverride');
  show('changeItemAction',{head:'Change Item',sub:lineLabel(l,S.chg),items:['Void Item','Change Quantity',noPrice?'Change Price (not available)':'Change Price'],back:changeItem,ok:a=>{
    if(a===2&&noPrice){S.err=offMsg('priceOverride');return render();}
    [voidItem,changeQty,changePrice][a]();}});
}
function voidItem(){
  const l=S.cart[S.chg];
  show('voidReason',{head:'Void Item',sub:'Select a reason for voiding item '+l.no+'.',items:codeLabels(VOID_REASONS),back:chgMenu,ok:r=>{
    const code=VOID_REASONS[r][0],seq=S.chg+1;
    if(l.px&&CONN())return possimLineChange('Removing the line from PosSim&hellip;',()=>PSA.deleteItem(S.px.returnId,l.px),()=>{S.cart.splice(S.cart.indexOf(l),1);if(!S.cart.some(x=>x.px))S.px.status='IN_PROGRESS';recordEvent('line_void',{itemId:l.no,lineType:l.type,receiptId:l.ref||null,quantity:l.qty,originalAmount:r2(l.price*l.qty),finalAmount:0,reasonCode:code,position:'before_tender',lineSequence:seq,xstoreColumn:'TRN_TRANS_LINEITM.VOID_FLAG',rtlog:'excluded_from_net_titem',possimReturnItemId:l.px});addLog('API','Line '+seq+' ('+l.no+') removed from PosSim return '+S.px.returnId+'. Reason '+code+'.');S.chg=-1;});
    S.cart.splice(S.chg,1);
    recordEvent('line_void',{itemId:l.no,lineType:l.type,receiptId:l.ref||null,quantity:l.qty,originalAmount:r2(l.price*l.qty),finalAmount:0,reasonCode:code,position:'before_tender',lineSequence:seq,xstoreColumn:'TRN_TRANS_LINEITM.VOID_FLAG',rtlog:'excluded_from_net_titem'});
    addLog('POS','Line '+seq+' ('+l.no+') voided. Reason '+code+'.');S.chg=-1;go('retScan');}});
}
function changeQty(){
  const l=S.cart[S.chg],max=maxQty(l);
  show('changeQuantity',{kind:'input',mode:'numeric',head:'Change Quantity',sub:'Enter the new quantity for '+l.no+' '+l.name+(max<99?' (1 to '+max+').':'.'),value:String(l.qty),back:chgMenu,ok:v=>{
    const q=Number(v);if(!(Number.isInteger(q)&&q>=1&&q<=max)){S.err='Enter a whole number from 1 to '+max+'.';return render();}
    if(q===l.qty)return go('retScan');
    const before=l.qty;
    if(l.px&&CONN())return possimLineChange('Changing the quantity in PosSim&hellip;',()=>PSA.updateItem(S.px.returnId,l.px,{quantity:q}),item=>{l.qty=Number(item.quantity);l.price=Number(item.actualUnitPrice);recordEvent('quantity_change',{itemId:l.no,lineType:l.type,receiptId:l.ref||null,beforeQuantity:before,afterQuantity:l.qty,direction:l.qty<before?'reduced':'increased',unitPrice:l.price,originalAmount:r2(l.price*before),finalAmount:r2(l.price*l.qty),xstoreTable:'TRSL_SALE_LINEITM',possimReturnItemId:l.px});addLog('API','Quantity for '+l.no+' changed from '+before+' to '+l.qty+' in PosSim.');});
    l.qty=q;
    recordEvent('quantity_change',{itemId:l.no,lineType:l.type,receiptId:l.ref||null,beforeQuantity:before,afterQuantity:q,direction:q<before?'reduced':'increased',unitPrice:l.price,originalAmount:r2(l.price*before),finalAmount:r2(l.price*q),xstoreTable:'TRSL_SALE_LINEITM'});
    addLog('POS','Quantity for '+l.no+' changed from '+before+' to '+q+'.');go('retScan');}});
}
function changePrice(){
  const l=S.cart[S.chg];
  show('changePrice',{kind:'input',head:'Change Price',sub:'Enter the new unit price for '+l.no+' '+l.name+'.',value:l.price.toFixed(2),back:chgMenu,ok:v=>{
    const n=r2(parseFloat(v));if(!(n>0)){S.err='Enter a price above zero.';return render();}
    if(n===l.price)return go('retScan');
    S.chgPrice=n;
    show('priceReason',{head:'Change Price',sub:'Select a reason for the price change.',items:codeLabels(PRICE_REASONS),back:changePrice,ok:r=>{
      const code=PRICE_REASONS[r][0],bought=l.bought||l.price;
      requireMarkdownApproval({action:'change_price',itemId:l.no,label:'Item '+l.no+' '+l.name,boughtAmount:bought,newAmount:n},mgr=>{
        const before=l.price;l.price=n;
        recordEvent('price_override',{itemId:l.no,lineType:l.type,receiptId:l.ref||null,quantity:l.qty,reasonCode:code,originalAmount:r2(before*l.qty),finalAmount:r2(n*l.qty),changeAmount:r2((n-before)*l.qty),beforeUnitPrice:before,afterUnitPrice:n,boughtUnitPrice:bought,approvingUserId:mgr,xstoreTable:'TRSL_RETAIL_PRICE_MOD',rtlog:'TDISC'});
        addLog('POS','Price for '+l.no+' changed from '+plain(before)+' to '+plain(n)+'. Reason '+code+'.');go('retScan');},()=>go('retScan'));}});}});
}

/* ---------- add discount (F5) ---------- */
function addDiscount(){
  if(!S.cart.length)return;
  S.disc={};
  show('discountType',{head:'Add Discount',sub:'Select the type of discount.',items:['Item Discount','Transaction Discount'],back:()=>go('retScan'),ok:t=>{S.disc={scope:t===0?'item':'transaction'};if(t===0)return discItem();discGroup();}});
}
// A transaction discount applies to the sale lines or the return lines. Ask only when the cart has both.
function discGroup(){
  const hasSale=S.cart.some(l=>l.type==='sale'),hasRet=S.cart.some(l=>l.type==='return');
  if(!allows('returnDiscount')){S.disc.group='sale';return discMethod();}
  if(!(hasSale&&hasRet)){S.disc.group=hasSale?'sale':'return';return discMethod();}
  show('discountGroup',{head:'Transaction Discount',sub:'Apply the discount to which items?',items:['Sale Items','Return Items'],back:addDiscount,ok:g=>{S.disc.group=g===0?'sale':'return';discMethod();}});
}
function discItem(){
  const ix=S.cart.map((l,i)=>i).filter(i=>allows('returnDiscount')||S.cart[i].type==='sale');
  show('discountItem',{head:'Item Discount',sub:'Select the item to discount.',items:ix.map(i=>lineLabel(S.cart[i],i)),back:addDiscount,ok:n=>{S.disc.line=ix[n];discMethod();}});
}
function discMethod(){
  show('discountMethod',{head:'Add Discount',sub:'Select how the discount is entered.',items:['Percent Off','Amount Off'],back:S.disc.scope==='item'?discItem:addDiscount,ok:m=>{S.disc.method=m===0?'percent':'amount';discValue();}});
}
// Sale lines the discount spreads across and the amount it is taken from.
function discTargets(){const ls=S.disc.scope==='item'?[S.cart[S.disc.line]]:S.cart.filter(l=>l.type===S.disc.group);return {ls,base:r2(ls.reduce((a,l)=>a+l.price*l.qty-(l.mdisc||0),0))};}
function discValue(){
  const t=discTargets(),pct=S.disc.method==='percent';
  show('discountAmount',{kind:'input',head:pct?'Percent Off':'Amount Off',sub:pct?'Enter the percent off (1 to 100).':'Enter the amount off (up to '+plain(t.base)+').',value:'',back:discMethod,ok:v=>{
    const n=r2(parseFloat(v));
    if(pct?!(n>0&&n<=100):!(n>0&&n<=t.base)){S.err=pct?'Enter a percent from 1 to 100.':'Enter an amount above zero and no more than '+plain(t.base)+'.';return render();}
    S.disc.value=n;discReason();}});
}
function discReason(){
  show('discountReason',{head:'Add Discount',sub:'Select a reason for the discount.',items:codeLabels(DISCOUNT_REASONS),back:discValue,ok:r=>{
    const code=DISCOUNT_REASONS[r][0],t=discTargets(),d=S.disc;
    const amount=d.method==='percent'?r2(t.base*d.value/100):d.value;
    const bought=r2(t.ls.reduce((a,l)=>a+(l.bought||l.price)*l.qty,0));
    requireMarkdownApproval({action:'manual_discount',itemId:d.scope==='item'?t.ls[0].no:null,label:d.scope==='item'?(t.ls[0].type==='return'?'Return item ':'Item ')+t.ls[0].no+' '+t.ls[0].name:'Transaction discount on '+(d.group==='return'?'return':'sale')+' items',boughtAmount:bought,newAmount:r2(t.base-amount)},mgr=>applyDiscount(code,t,d,amount,mgr),()=>go('retScan'));}});
}
function applyDiscount(code,t,d,amount,mgr){
    let left=amount;t.ls.forEach((l,i)=>{const base=l.price*l.qty-(l.mdisc||0);const part=i===t.ls.length-1?r2(left):r2(amount*base/t.base);l.mdisc=r2((l.mdisc||0)+part);left=r2(left-part);});
    recordEvent('manual_discount_applied',{itemId:d.scope==='item'?t.ls[0].no:null,lineType:t.ls[0].type,scope:d.scope,itemIds:t.ls.map(l=>l.no),reasonCode:code,discountType:'manual',method:d.method,percent:d.method==='percent'?d.value:null,originalAmount:t.base,finalAmount:r2(t.base-amount),changeAmount:r2(-amount),approvingUserId:mgr,xstoreTable:'TRSL_RETAIL_PRICE_MOD',rtlog:'TDISC'});
    addLog('POS',(d.scope==='item'?'Item':'Transaction')+' discount of '+plain(amount)+' applied. Reason '+code+'.');S.disc=null;go('retScan');
}

/* ---------- manage tills (F10 on sign-on) ---------- */
const tillUi=o=>Object.assign({m:'sale',label:S.tillFrom==='sale'?'Register Options':'Manage Tills'},o);
// Register Options (F8 on the sale screen) opens the same till menus for the cashier already signed on.
function registerOptions(){if(S.cart.length)return toast('Finish or cancel the current transaction first.');S.tillFrom='sale';tillMenu();}
function manageTills(){
  S.tillFrom='signon';S.pendingEmployee=null;S.signedInEmployee=null;
  show('tillLogin',tillUi({kind:'input',mode:'text',head:'Till Login',sub:'Scan or key your employee ID.',value:'',back:exitTills,ok:v=>{
    const emp=EMPLOYEES.find(x=>x.id===v);if(!emp){recordEvent('sign_on_failed',{stage:'employee_id',reason:'invalid_employee_id',purpose:'manage_tills'});S.err='Employee ID not recognized.';return render();}
    show('tillPassword',tillUi({kind:'input',mode:'text',password:true,head:'Till Login',sub:'Key your password.',value:'',back:manageTills,ok:pw=>{
      if(pw!=='demo1234'){recordEvent('sign_on_failed',{stage:'password',reason:'invalid_password',purpose:'manage_tills'});S.err='Password is not correct.';return render();}
      S.signedInEmployee=emp;recordEvent('sign_on_completed',{employeeId:emp.id,purpose:'manage_tills'});tillMenu();}}));}}));
}
function exitTills(){S.signedInEmployee=null;S.pendingEmployee=null;go('signOnId');}
function tillMenu(){show('tillMenu',tillUi({head:S.tillFrom==='sale'?'Register Options':'Manage Tills',sub:'Select an option.',items:['Till Options','Till Maintenance'],back:S.tillFrom==='sale'?()=>go('sale'):exitTills,ok:i=>i===0?tillOptions():tillMaint()}));}
function tillOptions(){show('tillOptions',tillUi({head:'Till Options',sub:'Select an option.',items:['Post Void','No Sale','Paid Out'],back:tillMenu,ok:i=>[postVoid,noSale,paidOut][i]()}));}
function tillMaint(){show('tillMaintenance',tillUi({head:'Till Maintenance',sub:'Select an option.',items:['Mid-day Deposit','Reconcile Till'],back:tillMenu,ok:i=>i===0?middayDeposit():reconcileTill()}));}
function tillMsg(head,lines,next){show('tillMessage',tillUi({kind:'msg',head,lines,ok:next}));}
// Till transactions (post void, no sale, paid out, deposit, reconcile) each use their own transaction number.
function tillTxn(){const t=S.txn;S.txn++;return t;}
function postVoid(){
  const today=new Date().toDateString(),list=S.history.filter(h=>!h.voided&&!h.training&&new Date(h.completedAt).toDateString()===today);
  if(!list.length)return tillMsg('Post Void',['There are no completed transactions today on this register.'],tillOptions);
  show('postVoidSelect',tillUi({head:'Post Void',sub:'Select the transaction to void. Only today\'s transactions can be voided.',items:list.map(h=>'Trans # '+h.txn+' · '+new Date(h.completedAt).toLocaleTimeString('en-US',{hour:'numeric',minute:'2-digit'})+' · '+(h.total<0?'Refund ':'Sale ')+plain(Math.abs(h.total))+' · '+h.tenderType),back:tillOptions,ok:i=>{
    S.pv=list[i];const h=S.pv;
    show('postVoidConfirm',tillUi({kind:'confirm',m:'alert',head:'Post Void',lines:['Void transaction '+h.txn+' ('+(h.total<0?'refund ':'sale ')+plain(Math.abs(h.total))+')?','This reverses the whole transaction.'],no:tillOptions,yes:()=>{
      show('postVoidReason',tillUi({head:'Post Void',sub:'Select a reason for the post void.',items:codeLabels(POST_VOID_REASONS),back:tillOptions,ok:r=>doPostVoid(POST_VOID_REASONS[r][0])}));}}));}}));
}
function doPostVoid(code){
  const h=S.pv,txn=tillTxn();h.voided=true;
  h.lines.forEach(l=>{if(l.type==='return'&&l.ref)PosApi.recordReturnedLine(l.ref,l.lineIdx,-l.qty);});
  if(h.tenderType==='Cash')PosApi.recordTillMovement('post_void',-h.total,txn);
  PosApi.removeRefund(h.txn);
  recordEvent('post_void',{voidedTransactionId:h.txn,voidedTransSeq:h.txn,originalTenderType:h.tenderType,originalResaTenderGroup:PosApi.getTenderGroup(h.tenderType),originalAmount:Math.abs(h.total),finalAmount:0,reasonCode:code,elapsedSecondsAfterComplete:Math.round((Date.now()-h.completedAt)/1000),xstoreTransTypCode:'POST_VOID',rtlog:'THEAD_PVOID'},txn);
  addLog('POS','Transaction '+h.txn+' post voided as transaction '+txn+'. Reason '+code+'.');
  tillMsg('Post Void',['Transaction '+h.txn+' has been voided.'],tillOptions);
}
function noSale(){
  show('noSaleReason',tillUi({head:'No Sale',sub:'Select a reason for opening the drawer.',items:codeLabels(NO_SALE_REASONS),back:tillOptions,ok:r=>{
    const code=NO_SALE_REASONS[r][0],txn=tillTxn();
    recordEvent('no_sale_drawer_open',{reasonCode:code,drawerOpened:!S.training,simulated:true,xstoreTransTypCode:'NO_SALE',rtlog:'THEAD_NOSALE'},txn);
    addLog('TENDER','No sale. Cash drawer opened. Reason '+code+'.');
    tillMsg('Cash Drawer',['The cash drawer is open.','Close the drawer, then press OK.'],tillOptions);}}));
}
function paidOut(){
  show('paidOutReason',tillUi({head:'Paid Out',sub:'Select a reason for the paid out.',items:codeLabels(PAID_OUT_REASONS),back:tillOptions,ok:r=>{
    const code=PAID_OUT_REASONS[r][0];
    show('paidOutAmount',tillUi({kind:'input',head:'Paid Out',sub:'Enter the amount paid out of the drawer.',value:'',back:paidOut,ok:v=>{
      const n=r2(parseFloat(v));if(!(n>0)){S.err='Enter an amount above zero.';return render();}
      const auth=PosApi.getPaidOutAuthorizedAmount(code),txn=tillTxn();
      if(!S.training)PosApi.recordTillMovement('paid_out',-n,txn);
      recordEvent('paid_out',{reasonCode:code,amount:n,authorizedAmount:auth,variance:r2(n-auth),xstoreTransTypCode:'TENDER_CONTROL',rtlog:'THEAD_PAIDOU'},txn);
      addLog('TENDER','Paid out '+plain(n)+'. Reason '+code+'.');
      tillMsg('Cash Drawer',['Paid out '+plain(n)+'. Take the cash from the drawer.','Close the drawer, then press OK.'],tillOptions);}}));}}));
}
function middayDeposit(){
  show('middayDeposit',tillUi({kind:'input',head:'Mid-day Deposit',sub:'Count the cash you are moving to the safe, then press OK.',value:'',back:tillMaint,ok:v=>{
    const n=r2(parseFloat(v));if(!(n>0)){S.err='Enter the counted amount.';return render();}
    const expected=r2(Math.max(0,PosApi.getExpectedTillCash()-PosApi.getReturnPolicy().openingFloat)),txn=tillTxn(),variance=r2(n-expected);
    if(!S.training)PosApi.recordTillMovement('safe_drop',-n,txn);
    recordEvent('safe_drop',{reasonCode:'PULL',tenderType:'Cash',resaTenderGroup:'CASH',expectedAmount:expected,declaredAmount:n,amount:n,variance,xstoreTransTypCode:'TENDER_CONTROL',rtlog:'THEAD_PULL'},txn);
    addLog('TENDER','Mid-day deposit of '+plain(n)+'. System expected '+plain(expected)+'.');
    tillMsg('Mid-day Deposit',['Declared: '+plain(n),'System: '+plain(expected),(variance<0?'Short: ':'Over: ')+plain(Math.abs(variance))],tillMaint);}}));
}
function reconcileTill(){
  show('reconcileTill',tillUi({kind:'input',head:'Reconcile Till',sub:'Count all the cash in the till, then press OK.',value:'',back:tillMaint,ok:v=>{
    const n=r2(parseFloat(v));if(!(n>=0)||v===''){S.err='Enter the counted amount.';return render();}
    const expected=PosApi.getExpectedTillCash(),txn=tillTxn(),variance=r2(n-expected);
    recordEvent('till_reconcile',{tenderType:'Cash',resaTenderGroup:'CASH',expectedAmount:expected,declaredAmount:n,variance,xstoreTable:'TSN_TNDR_CONTROL_TRANS',rtlog:'THEAD_CTILL'},txn);
    addLog('TENDER','Till reconciled. Declared '+plain(n)+', system '+plain(expected)+'.');
    tillMsg('Reconcile Till',['Tender: Cash','Declared: '+plain(n),'System: '+plain(expected),'Over/Short: '+(variance<0?'-':'')+plain(Math.abs(variance))],tillMaint);}}));
}

/* ---------- training mode (F7 on sign-on) ---------- */
function trainingKey(){
  const back=S.screen==='signOnPassword'?'signOnPassword':'signOnId';
  if(S.training)return show('trainingExit',{kind:'confirm',m:'alert',label:'Register Login',head:'Exit Training Mode',lines:['Leave training mode and go back to normal register use?'],no:()=>go(back),yes:()=>{
    const hour=new Date().getHours();recordEvent('training_mode_exit',{mode:'exit',storeLocalHour:hour,peakWindow:PosApi.isPeakHour(hour)},null);S.training=false;addLog('POS','Training mode ended.');go('signOnId');}});
  show('trainingEnter',{kind:'confirm',m:'alert',label:'Register Login',head:'Enter Training Mode',lines:['Training mode is for practice.','Transactions are not saved, the cash drawer does not open, and receipts are marked TRAINING.','Enter training mode?'],no:()=>go(back),yes:()=>{
    const hour=new Date().getHours();S.training=true;recordEvent('training_mode_enter',{mode:'enter',storeLocalHour:hour,peakWindow:PosApi.isPeakHour(hour),xstoreTransTypCode:'TRAINING_MODE_ENTRY',rtlog:'THEAD_NTRAIN'},null);addLog('POS','Training mode started. Sign on to practice.');go('signOnId');}});
}

/* ---------- screens ---------- */
// Render the informational panel used by the sale and scan screens.
function infoBody(first,err){return '<h3>REGISTER INFORMATION</h3><hr><p>'+first+'</p><p>If the barcode is missing or cannot be read, type the item number into the space below.</p><p>Select another function from the bottom row of keys.</p>'+(err?'<p class="err">'+esc(err)+'</p>':'');}
function signOnRight(){return '<div class="signon-placeholder"><div class="signon-brand">Harbor Market</div><div class="signon-image">Harbor Market</div></div>';}
function signOnRows(){return EMPLOYEES.map((x,i)=>'<div class="associate-row'+(i===S.associateSel?' on':'')+'" data-associate="'+i+'"><span></span><span>'+esc(x.name)+'</span><span>'+esc(x.id)+'</span></div>').join('');}
function signOnPanel(d){
  if(d.view==='associate')return '<div class="associate-panel"><div class="associate-head"><h2>COMMISSIONED ASSOCIATE</h2><p>Select an associate to receive commission for this sale.</p></div><div class="associate-table"><div class="associate-row associate-cols"><span>IN</span><span>NAME</span><span>EMPLOYEE ID</span></div>'+signOnRows()+'</div></div>';
  const password=d.screen==='signOnPassword';
  return '<div class="signon-panel"><div class="tabs signon-tabs">'+['INFO','TASKS','GOALS','MESSAGES','KEYPAD'].map((x,i)=>'<div class="tab'+(i===0?' on':'')+'"><span class="signon-icon">'+(i===0?'●':i===1?'✓':i===2?'◎':i===3?'✉':'▦')+'</span><span>'+x+'</span></div>').join('')+'</div><div class="signon-body"><div class="signon-form"><h2>Register Login</h2><input id="'+(password?'signOnPassword':'signOnId')+'" type="'+(password?'password':'text')+'" autocomplete="off" data-af="1"><p>'+ (password?'Key your password to complete sign on.':CONN()?'Key your PosSim user name to sign on.':'Scan or key your employee ID to sign on.')+'</p>'+(S.err?'<div class="signon-error">'+esc(S.err)+'</div>':'')+'</div></div></div>';
}
function associateIdPanel(){return '<div class="mbody list"><h3>Select Associate ID</h3><input id="associateId" class="cbox" inputmode="numeric" autocomplete="off" data-af="1">'+(S.err?'<div class="err2">'+esc(S.err)+'</div>':'')+'</div>';}
// Describe the active register screen, its inputs, and available function keys.
function build(){
  const sc=S.screen,c=calc();
  const dueAmt=Math.abs(c.total);
  switch(sc){
  case 'signOnId':return {m:'signon',label:'Register Login',view:'signon',screen:sc,onEnter:signOnId,body:null,row:[k('Back','Esc',()=>{},'disabled'),k('Help','F1',NA),k('Clock In/Out','F2',NA),k('View Schedule & Time','F3',NA),k('Change Password','F4',NA),k('Receipt Reprint Options','F5',NA),k('Balance Inquiry','F6',NA),gate('trainingMode',k(S.training?'Exit Training Mode':'Enter Training Mode','F7',trainingKey)),k('My Tasks','F8',NA),k('Item Lookup','F9',NA),gate('tillOperations',k('Manage Tills','F10',manageTills)),k('Flash Sales','F11',NA),k('Back Office','F12',NA)]};
  case 'signOnPassword':return {m:'signon',label:'Register Login',view:'signon',screen:sc,onEnter:signOnPassword,body:null,row:[k('Back','Esc',signOnCancel),k('Help','F1',NA),k('Clock In/Out','F2',NA),k('View Schedule & Time','F3',NA),k('Change Password','F4',NA),k('Receipt Reprint Options','F5',NA),k('Balance Inquiry','F6',NA),gate('trainingMode',k(S.training?'Exit Training Mode':'Enter Training Mode','F7',trainingKey)),k('My Tasks','F8',NA),k('Item Lookup','F9',NA),gate('tillOperations',k('Manage Tills','F10',manageTills)),k('Flash Sales','F11',NA),k('Back Office','F12',NA)]};
  case 'associateList':return {m:'associate',label:'Commissioned Associate',view:'associate',onEnter:confirmAssociate,pkeys:[k('Back','Esc',signOnCancel),k('Select By Associate ID','F8',()=>go('associateId')),k('OK','Enter',confirmAssociate)],row:[]};
  case 'associateId':return {m:'associate',label:'Select Associate ID',view:'associateId',onEnter:selectAssociateById,pkeys:[k('Back','Esc',()=>go('associateList')),k('OK','Enter',selectAssociateById)],row:[]};
  // Start a sale or begin the customer-search and profile portion of a return.
  case 'sale':return {m:'sale',label:'Sale',tab:'info',view:'main',body:infoBody('Scan the barcode on the product to be sold.',S.err),scan:{label:'Scan Item or UPC',hint:'Scan or key an item ID or UPC.',id:'scanIn'},onEnter:submitScan,
    row:[k('Cancel Sale','Esc',()=>{if(!S.cart.length&&!S.cust&&!(window.PosEvents&&window.PosEvents.getActiveSession()))return;cancelTxn();}),k('Help','F1',NA),k('Return Item','F2',startReturn),null,null,k('Sell Non-Merch','F5',NA),null,k('Extended Transaction','F7',NA),gate('tillOperations',k('Register Options','F8',registerOptions)),k('Find Item','F9',NA),S.cart.length?k('Add Tenders','F10',addTenders):null,k('Customer Options','F11',customerOptions),k('Resume Transaction','F12',NA)]};
  case 'custSearch':return {m:'return',label:'Return',view:'modal',head:'Customer Search',sub:'Enter search criteria.',dim:true,list:true,onEnter:doSearch,
    body:custFormHTML(),
    pkeys:[k('Back','Esc',()=>{if(S.custChange){const b=S.custChange.back;S.custChange=null;return go(b);}leaveReturn();}),k('Help','F1',NA),k('Change Country','F5',openCountry),k('Process','F8',doSearch)],row:[]};
  case 'custList':return {m:'return',label:'Return',view:'modal',head:'Customer Search Results',sub:'Select a customer.',dim:true,list:true,
    body:S.found.length?'<div class="clist"><div class="ch"><span>Name</span><span>Customer #</span><span>Phone</span><span>City</span></div>'+S.found.map((x,i)=>'<div class="cr'+(i===S.sel?' on':'')+'" data-sel="'+i+'"><span>'+esc(x.last+', '+x.first)+(x.company?'<small>'+esc(x.company)+'</small>':'')+'</span><span>'+x.id+'</span><span>'+x.phone+'</span><span>'+esc(x.city)+'</span></div>').join('')+'</div>':'<div class="none">'+(allows('createCustomer')?'No customers match. Choose New to add one from the search fields.':'No customers match. Press Back and change the search.')+'</div>',
    pkeys:[k('Back','Esc',()=>go('custSearch')),gate('createCustomer',k('New','F2',newCust)),k('Select and View','F3',viewCust),k('Select and Continue','F4',()=>assign(S.found[S.sel]))],row:[]};
  case 'custProfile':{const x=S.found[S.sel];return {m:'sale',label:'Return',view:'profile',cust:x,
    row:[k('Cancel','Esc',()=>go('custList')),k('Help','F1',NA),k('Assign and Continue','F2',()=>assign(x)),k('Edit Customer','F3',NA),k('Customer Options','F4',NA),null,null,null,null,null,k('Previous Tab','F10',NA),k('Next Tab','F11',NA),null]};}
  // Ask for proof of purchase and collect the information used to find a receipt.
  case 'retQuestion':return {m:'return',label:'Return',view:'modal',head:'Return',dim:true,
    body:'<div>Does the customer have the original receipt, original card, gift receipt or serial number for the item?</div>',
    pkeys:[k('Back','Esc',()=>go('custList')),k('Yes','Y',()=>{recordEvent('proof_type_selected',{choice:'receipt_or_other_proof'});addLog('RULE','Customer has proof of purchase. Looking up the original sale.');openFind();}),gate('blindReturn',k('No','N',()=>{recordEvent('proof_type_selected',{choice:'blind_return'});addLog('RULE','No receipt, card, gift receipt or serial number. Treated as a blind return.');S.retKind='blind';go('retScan');}))],row:[]};
  case 'retScan':return {m:'return',label:'Return',tab:'info',view:'main',onEnter:submitScan,
    body:infoBody('Scan the barcode on the product to be returned.',S.err),scan:{label:'Scan Item or UPC',hint:'Enter or scan the return item.',id:'scanIn'},
    row:[k('Cancel','Esc',cancelTxn),k('Help','F1',NA),k('Exit Return','F2',leaveReturn),gate('blindReturn',k('Return Item','F3',submitScan)),k('Change Item','F4',changeItem),S.cart.some(l=>l.type==='sale')?k('Add Discount','F5',addDiscount):gate('returnDiscount',k('Add Discount','F5',addDiscount)),k('Return Non-Merch','F6',NA),null,k('Find Receipt','F8',openFind),k('Item Lookup','F9',NA),S.cart.length?k('Add Tenders','F10',addTenders):null,k('Customer Options','F11',customerOptions),null].map((x,i)=>(!S.cart.length&&(i===4||i===5))?null:x)};
  case 'country':return {m:'return',label:'Return',view:'modal',head:'Change Country',sub:'Select a country.',dim:true,list:true,
    body:'<div class="opts">'+Object.keys(COUNTRIES).map((c,i)=>'<div class="opt'+(i===S.cIdx?' on':'')+'" data-ci="'+i+'"><span class="ic">'+c+'</span>'+COUNTRIES[c].name+'</div>').join('')+'</div>',
    pkeys:[k('Back','Esc',()=>go('custSearch')),k('OK','Enter',setCountry)],row:[]};
  // Search receipts, handle messages and manager override, then choose return lines.
  case 'receiptFind':{
    const r=S.ri||{gift:'No'};
    const off=id=>(id==='card'||id==='serial')&&!allows('cardSerialLookup');
    const fld=(id,lab,req,ph)=>'<div class="rif"><label for="ri_'+id+'">'+lab+'</label><div class="rif-c'+(req?' req':'')+'"><input id="ri_'+id+'" autocomplete="off" value="'+(off(id)?'':esc(r[id]||''))+'"'+(off(id)?' disabled placeholder="Not available when connected"':(ph?' placeholder="'+ph+'"':''))+(id==='barcode'?' data-af="1"':'')+'></div></div>';
    const or='<div class="rif or"><span>OR</span></div>';
    const gift='<div class="rif"><label for="ri_gift">Gift Receipt?</label><div class="rif-c"><select id="ri_gift"><option'+(r.gift==='No'?' selected':'')+'>No</option><option'+(r.gift==='Yes'?' selected':'')+'>Yes</option></select></div></div>';
    return {m:'return',label:'Return',view:'modal',head:'Return Information',sub:'Enter the original transaction information for the return item.',dim:true,list:true,tight:true,onEnter:lookupSale,
      body:gift+fld('barcode','Trans Barcode',true)+or+fld('ticket','Orig Ticket ID',true)+fld('date','Orig Trans Date',true,'MM/DD/YYYY')+fld('store','Orig Store ID',true)+fld('reg','Orig Register ID',true)+or+fld('card','Credit Card #')+or+fld('serial','Serial Number')+(S.err?'<div class="err2">'+esc(S.err)+'</div>':''),
      pkeys:[k('Back','Esc',()=>go('retQuestion')),k('Help','F1',NA),k('Process','F8',lookupSale)],row:[]};}
  case 'riskReview':{const r=S.review;if(!r){S.screen='sale';return build();}
    return {m:'alert',label:'Return',view:'modal',head:'Risk Review',sub:'The refund is on hold. Review the result before a manager decides.',dim:true,list:true,onEnter:()=>go('managerDecision'),
      body:riskReviewBody(r),pkeys:[k(r.leaveLabel,'Esc',r.leave),k('Manager Approval','Enter',()=>{r.err='';go('managerDecision');})],row:[]};}
  case 'managerDecision':{const r=S.review;if(!r){S.screen='sale';return build();}
    return {m:'alert',label:'Return',view:'modal',head:'Manager Decision',sub:'A manager signs in to approve or deny the refund.',dim:true,list:true,onEnter:()=>reviewDecide('APPROVE'),
      body:managerDecisionBody(r),pkeys:[k('Back','Esc',()=>{r.err='';go('riskReview');}),k('Deny','F3',()=>reviewDecide('DENY')),k('Approve','Enter',()=>reviewDecide('APPROVE'))],row:[]};}
  case 'returnMsg':return {m:'alert',label:'Return',view:'modal',head:'Return',dim:true,onEnter:()=>go(S.msgBack),
    body:'<div>'+esc(S.msg)+'</div>',pkeys:[k('OK','Enter',()=>go(S.msgBack))],row:[]};
  case 'managerOverride':return {m:'alert',label:'Return',view:'modal',head:'Manager Override',sub:'Return window exceeded.',dim:true,onEnter:checkPin,
    body:'<div style="width:100%"><div style="font-size:18px">Receipt '+S.sale.no+' is '+S.sale.daysAgo+' days old.<br>The return window is '+WINDOW+' days.</div><div style="font-size:15px;margin:16px 0 8px;opacity:.8">A manager must enter a PIN to continue.</div><input id="mgrPin" data-af="1" type="password" inputmode="numeric" class="cbox pin" autocomplete="off" placeholder="PIN">'+(S.err?'<div class="err2">'+esc(S.err)+'</div>':'')+'<div style="font-size:13px;opacity:.65;margin-top:10px">Demo PIN: 1234</div></div>',
    pkeys:[k('Back','Esc',()=>go('receiptFind')),k('Approve','Enter',checkPin)],row:[]};
  case 'receiptPick':return {m:'return',label:'Return',tab:'info',view:'main',sale:S.sale,onEnter:pickByScan,
    body:infoBody('Select the return item from the list on the right, or key or scan the item ID.',S.err),scan:{label:'Scan Item or UPC',hint:'Select return item from the list or key/scan item ID.',id:'scanIn'},
    row:[k('Back','Esc',()=>go('receiptFind')),k('Help','F1',NA),null,null,null,k('New Return','F5',openFind),null,k('Return Selected Item(s)','F7',returnSelected,'long'),k('Return All','F8',returnAll),k('Exit Return','F9',exitSaleReturn),null,null,null]};
  case 'receiptQty':{
    const s=S.sale;
    return {m:'return',label:'Return',view:'modal',head:'Return Quantity',sub:'Enter how many units to return for each item.',dim:true,list:true,onEnter:confirmQty,
      body:'<div class="rl-h"><span>Item</span><span>Paid</span><span>Left</span><span style="text-align:right">Return</span></div>'+S.multi.map((i,n)=>{const l=s.lines[i],e=eligible(s,i);return '<div class="rl-r"><span>'+l.no+' '+esc(l.name)+'<small>Bought x'+l.qty+'</small></span><span>'+plain(l.paid)+'</span><span>'+e+'</span><input id="rq_'+i+'" type="number" min="1" max="'+e+'" value="'+e+'"'+(n===0?' data-af="1" data-sel="1"':'')+'></div>';}).join('')+(S.err?'<div class="err2">'+esc(S.err)+'</div>':''),
      pkeys:[k('Back','Esc',()=>go('receiptPick')),k('Continue','Enter',confirmQty)],row:[]};}
  // Confirm blind-return eligibility and collect reason, comment, and price.
  case 'notInHistory':return {m:'return',label:'Return',view:'modal',head:'Item Not in Purchase History',dim:true,
    body:'<div><div>'+S.pend.no+' - '+esc(S.pend.name)+'</div><div style="margin-top:18px">is not in this customer\'s purchase history.</div><div style="margin-top:18px">Continue with return?</div></div>',
    pkeys:[k('Yes','Y',()=>{recordEvent('not_in_history_return_confirmed',{itemId:S.pend.no,confirmed:true});toReason();}),k('No','N',()=>{recordEvent('not_in_history_return_confirmed',{itemId:S.pend.no,confirmed:false});go('retScan');})],row:[]};
  case 'reason':return {m:'return',label:'Return',view:'modal',head:'Reason Code',sub:'Select a reason code from the list.',dim:true,list:true,
    body:'<div class="opts">'+REASONS.map((r,i)=>'<div class="opt'+(i===S.reasonIdx?' on':'')+'" data-ri="'+i+'">'+r[1]+'</div>').join('')+'</div>',
    pkeys:[k('Back','Esc',()=>go(S.retKind==='receipt'?(S.multi.length?'receiptQty':'receiptPick'):'retScan')),k('OK','Enter',setReason)],row:[]};
  case 'itemCondition':return {m:'return',label:'Return',view:'modal',head:'Item Condition',sub:'Select the condition of the returned item.',dim:true,list:true,onEnter:setCondition,
    body:'<div class="opts">'+ITEM_CONDITIONS.map((r,i)=>'<div class="opt'+(i===S.condIdx?' on':'')+'" data-ki="'+i+'">'+r[1]+'</div>').join('')+'</div>',
    pkeys:[k('Back','Esc',()=>go('reason')),k('OK','Enter',setCondition)],row:[]};
  case 'comment':return {m:'return',label:'Return',view:'modal',head:'Add Comment',sub:'Please enter a comment.',dim:true,
    body:'<textarea id="commentBox" class="cbox" data-af="1" placeholder="Type the actual reason if no code fits">'+esc(S.comment)+'</textarea>',noCenter:true,
    pkeys:[k('Back','Esc',()=>go('itemCondition')),k('OK','Enter',setComment)],row:[]};
  case 'price':{const p=S.override!=null?S.override:S.pend.price;return {m:'return',label:'Return',view:'modal',head:'Selected Return Price',dim:true,
    body:'<div>'+(S.override!=null?'Override price for item ':'Lowest price for item ')+S.pend.no+' '+esc(S.pend.name)+' is '+plain(p)+'</div>',
    pkeys:[k('Back','Esc',()=>go('comment')),gate('priceOverride',k('Price Override','F3',()=>go('priceOverride'))),k('OK','Enter',addReturnLine)],row:[]};}
  case 'priceOverride':return {m:'return',label:'Return',view:'modal',head:'Price Override',sub:'Enter the refund price per unit.',dim:true,onEnter:applyOverride,
    body:'<div style="width:100%"><input id="ovIn" data-af="1" data-sel="1" inputmode="decimal" class="cbox" style="height:56px;text-align:center" value="'+(S.override!=null?S.override:S.pend.price).toFixed(2)+'"></div>',
    pkeys:[k('Back','Esc',()=>go('price')),k('OK','Enter',applyOverride)],row:[]};
  // Complete tender selection, cash handling, receipt choice, and drawer actions.
  case 'tenderError':return {m:'alert',label:'Sale Tender',view:'modal',head:'Error',dim:true,
    body:'<div>A problem was found with credit card encryption.<div class="sm">Call the help desk at 1-800-555-0142.</div></div>',
    pkeys:[k('OK','Enter',()=>go('tenders'))],row:[]};
  case 'tenders':{
    const opts=tenderOptions();
    return {m:'tender',label:'Sale Tender',view:'modal',head:c.total<0?'Refund Tender Options':'Sale Tender Options',sub:'Select an option below.',dim:true,list:true,
    body:'<div class="opts">'+opts.map((t,n)=>'<div class="opt'+(t.index===S.tIdx?' on':'')+'" data-ti="'+t.index+'"><span class="ic">'+t.name.charAt(0)+'</span>'+esc(t.name)+'<span class="n">'+(n+1)+'</span></div>').join('')+'</div>',
    pkeys:[k('Back','Esc',()=>go(S.from)),k('Help','F1',NA),k('OK','Enter',pickTender)],row:[]};}
  case 'cash':{
    const q=[];const add=v=>{v=r2(v);if(v>0&&q.indexOf(v)<0)q.push(v);};
    if(c.total>0){add(c.total);add(Math.ceil(c.total));add(Math.ceil(c.total/5)*5);add(Math.ceil(c.total/10)*10);add(Math.ceil(c.total/50)*50);add(Math.ceil(c.total/100)*100);q.sort((a,b)=>a-b);}
    else add(dueAmt);
    const row=[k('Back','Esc',()=>go('tenders')),k('Help','F1',NA)];
    q.slice(0,8).forEach((v,i)=>row.push(k(plain(v),'F'+(i+2),()=>tenderCash(v))));
    return {m:'tender',label:'Sale Tender',view:'main',tab:'keypad',onEnter:submitCash,
      body:'<div class="pad" id="pad"><button data-kp="7">7</button><button data-kp="8">8</button><button data-kp="9">9</button><button data-kp="-">-</button><button data-kp="4">4</button><button data-kp="5">5</button><button data-kp="6">6</button><button data-kp="bs">&larr;</button><button data-kp="1">1</button><button data-kp="2">2</button><button data-kp="3">3</button><button class="en" data-kp="en">&crarr;</button><button class="z" data-kp="0">0</button><button class="dot" data-kp=".">.</button></div>',bare:true,
      scan:{label:'Tender',hint:c.total>0?'Enter cash amount.':'Cash refund. Confirm the exact amount.',id:'cashIn',value:dueAmt.toFixed(2),icon:'$',sel:true},row};}
  case 'receipt':return {m:'tender',label:'Sale Tender',view:'modal',head:c.total<0?'Return Complete?':'Sale Complete?',dim:false,
    body:'<div>Select a receipt method.</div>',
    pkeys:[k('Back','Esc',()=>{S.tender=null;go('cash');}),k('Email','F4',()=>finishRcpt('email')),k('Print Only','F8',()=>finishRcpt('print'))],row:[]};
  case 'drawer':return {m:'tender',label:'Sale Tender',view:'modal',head:'Cash Drawer',dim:false,
    body:'<div>'+(c.total>0?'Change Due: '+plain(S.tender.change):'Refund Due: '+plain(dueAmt))+'<div class="sm">'+(S.training?'Training mode: the cash drawer does not open.':(c.total>0?'Hand the change to the customer.':'Count the cash out to the customer.'))+'</div></div>',
    pkeys:[c.lines.some(l=>l.type==='return')?gate('cancelAfterDrawer',k('Cancel','Esc',cancelAfterDrawer)):k('Cancel','Esc',cancelAfterDrawer),k('OK','Enter',finish)],row:[]};
  default:return sharedPrompt(sc);
  }
}
// Draw the shared prompts used by Change Item, Add Discount, Manage Tills and Training Mode.
function sharedPrompt(sc){
  const u=S.ui;
  if(!u||u.name!==sc)return {m:'alert',label:'Register',view:'modal',head:'Register',dim:true,body:'<div>Screen not available.</div>',pkeys:[k('OK','Enter',()=>go('signOnId'))],row:[]};
  const base={m:u.m||'return',label:u.label||'Return',view:'modal',head:u.head,sub:u.sub,dim:true,row:[]};
  const err=S.err?'<div class="err2">'+esc(S.err)+'</div>':'';
  const text=()=>'<div>'+(u.lines||[]).map(esc).join('<br>')+'</div>';
  if(u.kind==='input'){const ok=()=>{const el=document.getElementById('uiIn');u.ok(el?el.value.trim():'');};return Object.assign(base,{onEnter:ok,body:'<div style="width:100%"><input id="uiIn" data-af="1" data-sel="1" type="'+(u.password?'password':'text')+'" inputmode="'+(u.mode||'decimal')+'" class="cbox" autocomplete="off" style="height:56px;text-align:center" value="'+esc(u.value||'')+'">'+err+'</div>',pkeys:[k('Back','Esc',u.back),k('OK','Enter',ok)]});}
  if(u.kind==='confirm')return Object.assign(base,{body:text(),pkeys:[k('No','N',u.no),k('Yes','Y',u.yes)]});
  if(u.kind==='msg')return Object.assign(base,{onEnter:u.ok,body:text(),pkeys:[k('OK','Enter',u.ok)]});
  const ok=()=>u.ok(u.idx);
  return Object.assign(base,{list:true,onEnter:ok,body:'<div class="opts">'+u.items.map((t,i)=>'<div class="opt'+(i===u.idx?' on':'')+'" data-oi="'+i+'">'+esc(t)+'</div>').join('')+'</div>'+err,pkeys:[k('Back','Esc',u.back),k('OK','Enter',ok)]});
}

/* ---------- rendering ---------- */
// Draw the original-sale panel used while selecting return items.
function salePanel(d){
  const s=d.sale;
  const rows=s.lines.map((l,i)=>{const e=eligible(s,i),on=S.pickSel.indexOf(i)>-1;return '<div class="line sale pick'+(on?' picked':'')+(e?'':' gone')+'" data-pk="'+i+'"><div class="c1"><b>Sale</b><span>'+l.no+'</span></div><div class="c2">'+l.qty+'</div><div class="c3">'+esc(l.name)+(e===0?'<small>Already returned</small>':e<l.qty?'<small>'+e+' left to return</small>':'')+'</div><div class="c4">'+money(l.paid)+'</div><div class="c5">'+money(r2(l.paid*l.qty))+'</div></div>';}).join('');
  const sub=saleTotal(s),tax=CONN()?0:r2(sub*0.08),items=s.lines.reduce((a,l)=>a+l.qty,0);
  const head=S.cust?'<div class="rhead cust">'+esc(S.cust.first+' '+S.cust.last)+'</div>':'';
  return '<div class="rp">'+head+'<div class="thead"><div class="c1">TRANS # '+s.no+'</div><div class="c2">QTY</div><div class="c3">DESCRIPTION</div><div class="c4">UNIT PRICE</div><div class="c5">EXT PRICE</div></div><div class="rows">'+rows+'</div><div class="tot"><div><span>Items</span><span>'+items+'</span></div><div><span>Tax</span><span>'+money(tax)+'</span></div><div><span>Fees</span><span>$0.00</span></div><div><span>Subtotal</span><span>'+money(sub)+'</span></div></div><div class="due"><span>Associate: '+esc(S.commissionedAssociate?S.commissionedAssociate.name:'Not selected')+'</span><b>Sale Total '+plain(r2(sub+tax))+' &rsaquo;</b></div></div>';
}
// Draw the transaction cart, including sale, return, tender, tax, and total rows.
function rightPanel(d,c){
  if(d.sale)return salePanel(d);
  const rows=c.lines.map(l=>'<div class="line '+l.type+'"><div class="c1"><b>'+(l.type==='return'?'Return':'Sale')+'</b><span>'+l.no+'</span></div><div class="c2">'+l.qty+'</div><div class="c3">'+esc(l.name)+(l.type==='return'&&l.reason?'<small>'+esc(reasonName(l.reason))+(l.condition?' · '+esc(condName(l.condition)):'')+(l.comment?': '+esc(l.comment):'')+'</small>':'')+(l.type==='return'&&l.kind?'<small>'+(l.kind==='receipt'?'Receipt #'+esc(l.ref):'Blind return')+'</small>':'')+'</div><div class="c4">'+(l.type==='return'?money(-l.price):money(l.price))+'</div><div class="c5">'+money(l.ext)+'</div></div>'+(l.disc?'<div class="sub"><div></div><div></div><div class="c3">Spend &gt;= $500 Get $50 Off</div><div class="c4"></div><div class="c5">'+money(-l.disc)+'</div></div>':'')+(l.mdisc?'<div class="sub"><div></div><div></div><div class="c3">Manual Discount</div><div class="c4"></div><div class="c5">'+money(l.type==='return'?l.mdisc:-l.mdisc)+'</div></div>':'')).join('');
  let extra='',label='Amount Due',amt=plain(c.total);
  if(S.tender){
    extra='<div class="line tend"><div class="c1"><b>Tender</b></div><div class="c2"></div><div class="c3">'+esc(TENDERS[S.tIdx]||'Cash')+'</div><div class="c4"></div><div class="c5">'+(c.total<0?money(-S.tender.amount):money(S.tender.amount))+'</div></div>';
    if(S.tender.change>0)extra+='<div class="line tend"><div class="c1"><b>Change</b></div><div class="c2"></div><div class="c3">Cash</div><div class="c4"></div><div class="c5">'+money(-S.tender.change)+'</div></div>';
    if(c.total>0){label='Change Due';amt=plain(S.tender.change);}else{label='Refund Due';}
  }else if(c.total<0){label='Refund';}
  const head=S.cust?'<div class="rhead cust">'+esc(S.cust.first+' '+S.cust.last)+'</div>':'';
  return '<div class="rp'+(d.dim?' dim':'')+'">'+head+'<div class="thead"><div class="c1">TRANS # '+S.txn+'</div><div class="c2">QTY</div><div class="c3">DESCRIPTION</div><div class="c4">UNIT PRICE</div><div class="c5">EXT PRICE</div></div><div class="rows">'+rows+extra+'</div><div class="tot"><div><span>Items</span><span>'+c.items+'</span></div><div><span>Tax</span><span>'+money(c.tax)+'</span></div><div><span>Fees</span><span>$0.00</span></div><div><span>Subtotal</span><span>'+money(c.subtotal)+'</span></div></div><div class="due"><span>Associate: '+esc(S.commissionedAssociate?S.commissionedAssociate.name:'Not selected')+'</span><b>'+label+' '+amt+' &rsaquo;</b></div></div>';
}
// Render the selected customer's read-only profile and activity stream.
function profileHTML(x){
  const f=(l,v)=>'<label>'+l+'</label><input readonly value="'+esc(v||'')+'">';
  const ev=x.activity.map(a=>'<div class="d">'+a[0]+'</div><div class="ev">'+esc(a[1])+a[2].map(t=>'<span>'+esc(t)+'</span>').join('')+'</div>').join('')||'<div class="ev">No activity yet.</div>';
  return '<div class="prof"><div class="phead"><b>'+esc(x.first+' '+x.last)+'</b><span>Customer #: '+x.id+'</span><span>Customer Since: '+x.since+'</span></div><div class="ptabs"><span class="on">Contact Information</span><span>Groups &amp; Personalization</span><span>Purchase History</span><span>Customer Accounts</span><span>Tasks</span><span>Loyalty &amp; Awards</span><span>Comments</span><span>Addresses</span><span>House Account</span><span>Wish List</span></div><div class="pbody"><div class="pform"><div class="pname"><span>First Name</span><input readonly value="'+esc(x.first)+'"><span>Last</span><input readonly value="'+esc(x.last)+'"><span>Company</span><input readonly value="'+esc(x.company)+'"><span>Type</span><input readonly value="Default"></div><div class="pf"><h4>Address</h4>'+f('Address',x.address)+f('Postal Code',x.postal)+f('City',x.city)+f('State',x.state)+'<h4>Phone / Email</h4>'+f('Home',x.phone)+f('Email Receipts','No')+f('Work','')+f('Mobile','')+f('Email','')+'</div></div><aside class="stream"><h3>Activity Stream</h3><div class="sl">'+ev+'</div></aside></div></div>';
}
// Render the register side of the app from the current screen description.
function renderStage(){
  const d=build();DEF=d;KEYS=[];
  const c=calc();
  const reg=(key,cls)=>{const id=KEYS.push(key)-1;return '<button type="button" class="k '+cls+(key.cls?' '+key.cls:'')+'" data-kid="'+id+'"><span>'+esc(key.label)+'</span><span class="kh">'+key.hot+'</span></button>';};
  let main='';
  if(d.view==='profile'){main='<div class="main">'+profileHTML(d.cust)+'</div>';}
  else if(d.view==='signon'){main='<div class="main signon-main">'+signOnPanel(d)+signOnRight()+'</div>';}
else if(d.view==='associate'){main='<div class="main signon-main"><div class="associate-left">'+signOnPanel(d)+'<div class="pkeys">'+d.pkeys.map(x=>reg(x,'pk')).join('')+'</div></div>'+signOnRight()+'</div>';}
  else if(d.view==='associateId'){main='<div class="main"><div class="lp"><div class="mhead"><h2>Select Associate ID</h2><p>Enter an employee ID.</p></div>'+associateIdPanel()+'<div class="pkeys">'+d.pkeys.map(x=>reg(x,'pk')).join('')+'</div></div>'+signOnRight()+'</div>';}
  else{
    let left='';
    if(d.view==='main'){
      const tabs=['info','coupons','messages','keypad'].map(t=>'<div class="tab'+(d.tab===t?' on':'')+'">'+ICONS[t]+'<span>'+t.toUpperCase()+'</span></div>').join('');
      const sc=d.scan;
      left='<div class="lp"><div class="tabs">'+tabs+'</div>'+(d.bare?d.body:'<div class="lbody">'+d.body+'</div>')+'<div class="scan"><div class="sf"><label for="'+sc.id+'">'+sc.label+'</label><input id="'+sc.id+'" autocomplete="off" inputmode="'+(sc.icon?'decimal':'text')+'" value="'+(sc.value||'')+'" data-af="1"'+(sc.sel?' data-sel="1"':'')+'><div class="hint">'+sc.hint+'</div></div><div class="bc">'+(sc.icon?sc.icon:'<i></i>')+'</div></div></div>';
    }else{
      left='<div class="lp"><div class="mhead"><h2>'+d.head+'</h2>'+(d.sub?'<p>'+d.sub+'</p>':'')+'</div><div class="mbody'+(d.list?' list':'')+'">'+d.body+'</div><div class="pkeys">'+d.pkeys.map(x=>reg(x,'pk')).join('')+'</div></div>';
    }
    main='<div class="main">'+left+rightPanel(d,c)+'</div>';
  }
  const slots=(d.row||[]).concat(Array(13).fill(null)).slice(0,13);
  const row='<div class="row13">'+slots.map(x=>x?reg(x,'row'):'<div class="slot"></div>').join('')+'</div>';
  const now=new Date();
  const status='<div class="status"><span class="kb"><svg width="30" height="22" viewBox="0 0 30 22"><rect x="1" y="3" width="28" height="17" rx="2" fill="none" stroke="currentColor" stroke-width="2"/><path d="M5 8h2M10 8h2M15 8h2M20 8h2M24 8h2M7 12h2M12 12h2M17 12h2M22 12h2M8 16h14" stroke="currentColor" stroke-width="1.6"/></svg></span><span class="md">'+(S.training?'TRAINING':d.label)+'</span><span class="cs">'+esc(signedInName())+'</span><span class="off">'+(CONN()?'PosSim':'Offline')+'</span><span class="st">Harbor Market 104</span><span class="rg">Register: 1</span><span class="dt"><span id="dte">'+now.toLocaleDateString('en-US',{month:'2-digit',day:'2-digit',year:'numeric'})+'</span><span id="clk">'+now.toLocaleTimeString('en-US',{hour:'numeric',minute:'2-digit'})+'</span></span><span class="hp">? F1</span></div>';
  let html=main+row+'<div class="band"></div>'+status;
  if(S.approval){KEYS=[];html=html.replace(/ data-kid="\d+"/g,' disabled').replace(/ data-af="1"/g,'')+approvalHTML();DEF={onEnter:S.approval.login};}
  else if(S.assess||S.busy){KEYS=[];html=html.replace(/ data-kid="\d+"/g,' disabled').replace(/ data-af="1"/g,'')+waitingHTML();DEF={};}
  const reg_=$('#reg');
  reg_.setAttribute('data-m',d.m);reg_.classList.toggle('training',S.training);
  reg_.innerHTML=html;
  const af=reg_.querySelector('[data-af]');
  if(af){try{af.focus({preventScroll:true});}catch(e){af.focus();}if(af.dataset.sel&&af.select)af.select();}
  const mb=reg_.querySelector('.mbody');
  if(d.noCenter&&mb){mb.style.display='block';mb.style.placeItems='stretch';mb.style.padding='14px 22px';}
}
// Update the guide, sample shortcuts, workflow progress, activity, and last receipt.
function renderSide(){
  const sc=S.screen;
  let step=STEPMAP[sc];
  if(sc==='retScan')step=S.cart.some(l=>l.type==='return')?12:7;
  if(sc==='sale')step=S.cart.some(l=>l.type==='return')?12:3;
  let nt=(CFG&&CFG.isConnected()&&CONNECTED_NOW[sc])||NOW[sc]||'';
  if(sc==='tenders'){
    const dt=defaultTender();
    if(CONN()&&S.px&&S.px.basis==='BLIND')nt='A blind return can only be Store Credit. Press OK to send it to PosSim for manager review.';
    else if(dt>0)nt='The original sale was paid by card, so '+TENDERS[dt]+' is pre-selected. Press OK to try it, or choose Cash.';
  }
  $('#now').innerHTML='<b>Do this now</b>'+esc(nt);
  const chipBtn=(n,label)=>'<button type="button" class="chip" data-fill="'+esc(n)+'">'+esc(n)+' '+esc(label)+'</button>';
  const chips=sc==='sale'?'<span style="font-size:13px;color:var(--muted);align-self:center">Fill the scan field:</span>'+Object.keys(ITEMS).map(n=>chipBtn(n,ITEMS[n].name)).join(''):(sc==='retScan'&&allows('blindReturn')?(CONN()?'<span style="font-size:13px;color:var(--muted);align-self:center">Catalogue SKUs. PosSim sets the price:</span>'+CATALOGUE_SKUS.map(x=>chipBtn(x[0],x[1])).join(''):'<span style="font-size:13px;color:var(--muted);align-self:center">Fill the scan field:</span>'+Object.keys(ITEMS).map(n=>chipBtn(n,ITEMS[n].name)).join('')):'');
  let chips2=chips;
  if(sc==='receiptFind'){
    const own=customerSales(),late=x=>!CONN()&&x.daysAgo>WINDOW;// PosSim has no return window.
    chips2=own.length?'<span style="flex:1 1 100%;font-size:13px;color:var(--muted)">Fill the form for '+esc((S.cust.first+' '+S.cust.last).trim())+'\'s purchases'+(CONN()?' in PosSim':'')+':</span>'+own.map(x=>{
      const gone=x.lines.every((l,i)=>eligible(x,i)===0),tag=gone?(CONN()?'already returned or on hold':'already returned'):late(x)?'outside '+WINDOW+' days':'returnable';
      const b=(m,t)=>'<button type="button" class="chip" data-rfill="'+esc(x.no)+'|'+m+'">'+t+'</button>';
      return '<span class="tg '+(gone||late(x)?'bad':'ok')+'" style="flex:1 1 100%;font-size:13px;font-weight:600">#'+esc(x.no)+' &middot; '+saleDate(x)+(x.tender?' &middot; '+esc(x.tender):'')+' &middot; '+plain(saleTotal(x))+' &middot; '+tag+'</span>'+b('barcode','Barcode')+b('ticket','Ticket details')+(x.cardLast&&allows('cardSerialLookup')?b('card','Card'):'')+(x.lines.some(l=>l.serial)&&allows('cardSerialLookup')?b('serial','Serial'):'');
    }).join(''):'<span style="font-size:13px;color:var(--muted)">This customer has no purchases on file. '+(allows('blindReturn')?'Type any receipt details, or press Back and choose No for a blind return.':'Type any receipt details.')+'</span>';
  }
  $('#chips').innerHTML=chips2;
  $('#steps').innerHTML=STEPS.map((s,i)=>'<li class="'+(i<step?'done':i===step?'cur':'')+'">'+s+'</li>').join('');
  $('#log').innerHTML=S.log.length?S.log.map(l=>'<li><span class="t">'+l.t+'</span><span class="g">'+l.tag+'</span><span class="e">'+esc(l.msg)+'</span></li>').join(''):'<li><span class="t"></span><span class="g"></span><span class="e">Nothing yet. Press Return Item on the register to begin.</span></li>';
  renderEventHistory();
  const r=$('#rcpt');
  if(S.last){
    const L=S.last,c=L.c;
    r.hidden=false;
    r.innerHTML='<div class="card" style="width:100%"><h2>Last receipt</h2><div class="paper">'+(L.training?'<div class="c"><b>*** TRAINING ***</b></div>':'')+'<div class="c"><b>HARBOR MARKET 104</b><br>Register 1 &middot; '+esc(L.cashier?L.cashier.name:'Not signed in')+'<br>'+L.date.toLocaleString('en-US',{dateStyle:'short',timeStyle:'short'})+'<br>Trans # '+L.txn+'</div><hr>'+c.lines.map(l=>'<div class="r"><span>'+(l.type==='return'?'RETURN ':'')+l.no+' '+esc(l.name)+'</span><span>'+money(l.ext)+'</span></div>'+(l.disc?'<div class="r"><span>&nbsp;&nbsp;Spend &gt;= $500 Get $50 Off</span><span>'+money(-l.disc)+'</span></div>':'')+(l.mdisc?'<div class="r"><span>&nbsp;&nbsp;Manual Discount</span><span>'+money(l.type==='return'?l.mdisc:-l.mdisc)+'</span></div>':'')+(l.type==='return'&&l.reason?'<div class="r"><span>&nbsp;&nbsp;Reason: '+esc(reasonName(l.reason))+'</span><span></span></div>':'')+(l.type==='return'&&l.ref?'<div class="r"><span>&nbsp;&nbsp;Original receipt #'+esc(l.ref)+'</span><span></span></div>':'')).join('')+'<hr><div class="r"><span>Subtotal</span><span>'+money(c.subtotal)+'</span></div><div class="r"><span>Tax</span><span>'+money(c.tax)+'</span></div><div class="r"><b>'+(c.total<0?'REFUND':'TOTAL')+'</b><b>'+plain(c.total)+'</b></div><div class="r"><span>'+esc(L.tenderName||'Cash')+'</span><span>'+(c.total<0?money(-L.tender.amount):money(L.tender.amount))+'</span></div>'+(L.tender.change>0?'<div class="r"><span>Change</span><span>'+money(-L.tender.change)+'</span></div>':'')+(L.cust?'<hr><div class="c">Customer '+L.cust.id+'</div>':'')+(L.associate?'<hr><div class="c">Associate '+esc(L.associate.name)+'</div>':'')+(L.training?'<div class="c"><b>*** TRAINING ***</b></div>':'')+'</div></div>';
  }else{r.hidden=true;r.innerHTML='';}
}
// Show the persisted structured event timeline, newest first.
function renderEventHistory(){
  if(!window.PosEvents)return;
  const all=window.PosEvents.getBatch(),count=$('#eventCount'),list=$('#eventList'),warning=$('#eventStorageWarning'),last=window.PosEvents.getLastSentBatch();
  if(!count||!list||!warning)return;
  count.textContent=all.length+' event'+(all.length===1?'':'s')+' in this batch'+(last?' · last sent: '+last.eventCount:'');
  warning.hidden=!window.PosEvents.getStorageError();
  warning.textContent=window.PosEvents.getStorageError()?'Event history could not be fully saved in this browser: '+window.PosEvents.getStorageError():'';
  list.innerHTML=all.slice(-40).reverse().map(event=>'<li><time>'+esc(new Date(event.occurredAt).toLocaleString())+'</time><b>#'+(event.batchSequence||event.sequence)+' '+esc(event.type)+'</b><span>'+esc(JSON.stringify(event.details))+'</span></li>').join('')||'<li>No events in this batch yet.</li>';
}
// Keep the register, guide panel, and scale synchronized after a state change.
function render(){renderStage();renderSide();fit();}
// Scale the fixed-size register to the available container width.
function fit(){
  const w=$('#regwrap').clientWidth,s=Math.max(.62,Math.min(1,w/1100));
  $('#reg').style.transform='scale('+s+')';
  const z=$('#regsize');z.style.width=(1100*s)+'px';z.style.height=(690*s)+'px';
}

/* ---------- events ---------- */
// Delegate register clicks so newly rendered keys and rows keep working.
document.addEventListener('click',e=>{
  const t=e.target;
  if((S.approval||S.assess||S.busy)&&!t.closest('.ovl')&&!t.closest('#resetBtn')&&!t.closest('#demoRisk'))return;
  const kb=t.closest('[data-kid]');if(kb){const key=KEYS[+kb.dataset.kid];if(key&&!key.disabled)key.action();return;}
  const ar=t.closest('[data-associate]');if(ar&&S.screen==='associateList'){selectAssociate(+ar.dataset.associate);return;}
  const sel=t.closest('[data-sel]');if(sel&&sel.classList.contains('cr')){S.sel=+sel.dataset.sel;recordEvent('customer_result_selected',{customerId:S.found[S.sel]?S.found[S.sel].id:null,resultIndex:S.sel});render();return;}
  const ki=t.closest('[data-ki]');if(ki){S.condIdx=+ki.dataset.ki;render();return;}
  const ri=t.closest('[data-ri]');if(ri){S.reasonIdx=+ri.dataset.ri;recordEvent('return_reason_option_selected',{reasonCode:REASONS[S.reasonIdx][0]});render();return;}
  const oi=t.closest('[data-oi]');if(oi&&S.ui&&S.ui.name===S.screen){S.ui.idx=+oi.dataset.oi;render();return;}
  const ti=t.closest('[data-ti]');if(ti){S.tIdx=+ti.dataset.ti;render();return;}
  const ci=t.closest('[data-ci]');if(ci){S.cIdx=+ci.dataset.ci;render();return;}
  const pk=t.closest('[data-pk]');if(pk){togglePick(+pk.dataset.pk);return;}
  const rf=t.closest('[data-rfill]');if(rf){
    const [no,m]=rf.dataset.rfill.split('|'),x=findSale(no);if(!x)return;
    const g=(S.ri&&S.ri.gift)||'No';S.ri={gift:g};
    if(m==='barcode')S.ri.barcode=x.barcode;
    else if(m==='ticket'){S.ri.ticket=x.no;S.ri.date=saleDate(x);S.ri.store=x.store;S.ri.reg=x.reg;}
    else if(m==='card')S.ri.card='4111 1111 1111 '+x.cardLast;
    else if(m==='serial'){const l=x.lines.find(z=>z.serial);S.ri.serial=l?l.serial:'';}
    S.err='';render();return;}
  const kp=t.closest('[data-kp]');if(kp){
    const el=document.getElementById('cashIn');if(!el)return;const v=kp.dataset.kp;
    if(v==='en'){submitCash();return;}
    if(v==='bs'){el.value=S.cashFresh?'':el.value.slice(0,-1);S.cashFresh=false;return;}
    if(v==='-')return;
    if(S.cashFresh){el.value='';S.cashFresh=false;}
    if(v==='.'&&el.value.indexOf('.')>-1)return;
    el.value+=v;return;
  }
  const fl=t.closest('[data-fill]');if(fl){const el=document.getElementById('scanIn');if(el){el.value=fl.dataset.fill;S.scanSource='scanner';S.scanKeys=[];el.focus();}return;}
});
// Translate keyboard shortcuts into the same actions as the on-screen function keys.
document.addEventListener('keydown',e=>{
  const t=e.target,tag=t&&t.tagName,typing=tag==='INPUT'||tag==='TEXTAREA'||tag==='SELECT';
  if(S.assess||S.busy){if(e.key==='Enter'||e.key==='Escape'||/^F([1-9]|1[0-2])$/.test(e.key))e.preventDefault();return;}
  if(S.approval){if(e.key==='Escape'){e.preventDefault();S.approval.cancel();}else if(e.key==='Enter'){e.preventDefault();S.approval.login();}else if(e.key==='F3'&&S.approval.deny){e.preventDefault();S.approval.deny();}else if(/^F([1-9]|1[0-2])$/.test(e.key))e.preventDefault();return;}
  if(S.screen==='associateList'&&!typing&&(e.key==='ArrowDown'||e.key==='ArrowUp')){e.preventDefault();const delta=e.key==='ArrowDown'?1:-1;const next=(S.associateSel+delta+EMPLOYEES.length)%EMPLOYEES.length;S.associateSel=next;recordEvent('ui_keyboard_action',{key:e.key,action:'highlight_commissioned_associate',associateId:EMPLOYEES[next].id});render();return;}
  if(S.ui&&S.ui.name===S.screen&&S.ui.items&&!typing&&(e.key==='ArrowDown'||e.key==='ArrowUp')){e.preventDefault();const n=S.ui.items.length;S.ui.idx=(S.ui.idx+(e.key==='ArrowDown'?1:-1)+n)%n;render();return;}
  let hot=null;
  if(e.key==='Escape')hot='Esc';
  else if(/^F([1-9]|1[0-2])$/.test(e.key))hot=e.key;
  else if(e.key==='Enter')hot='Enter';
  else if(!typing&&!e.ctrlKey&&!e.metaKey&&!e.altKey){
    const u=e.key.toUpperCase();
    if(u==='Y'||u==='N')hot=u;
    else if(S.screen==='tenders'&&/^[1-9]$/.test(e.key)){
      const opts=tenderOptions();
      if(+e.key<=opts.length){recordEvent('ui_shortcut_activated',{key:e.key,action:'select_tender_option',optionIndex:+e.key-1});S.tIdx=opts[+e.key-1].index;render();return;}
    }
  }
  if(!hot)return;
  if(hot==='Enter'){
    if(tag==='TEXTAREA'||tag==='BUTTON')return;
    if(DEF.onEnter){e.preventDefault();recordEvent('ui_keyboard_action',{key:'Enter',action:'submit_active_screen'});DEF.onEnter();return;}
  }
  const key=KEYS.find(x=>x.hot===hot&&!x.disabled);
  if(key){e.preventDefault();recordEvent('ui_shortcut_activated',{key:hot,action:key.label});key.action();}
});
// Time each character typed into the scan field so a scanner burst can be told apart from typing.
document.addEventListener('keydown',e=>{const t=e.target;if(!t||t.id!=='scanIn'||e.key.length!==1)return;if(!t.value){S.scanKeys=[];S.scanSource=null;}S.scanKeys.push(performance.now());if(S.scanSource==='scanner')S.scanSource=null;},true);
// Restart sample data and clear transaction state without reloading the page.
// Restart also signs the register out of PosSim. PosSim keeps its own records; restart that backend to reset them.
function restartSimulation(message){S.approval=null;recordEvent('simulation_restarted',{cartLineCount:S.cart.length});if(window.PosEvents)window.PosEvents.finishReturnSession('interrupted','simulation_restarted');if(S.signedInEmployee&&S.signedInEmployee.possim&&PSA)possimSignOff();PosApi.reset();S=fresh();if(window.PosEvents)window.PosEvents.startBatch('simulation_restarted');render();toast(message||'Simulation restarted.');}
$('#resetBtn').addEventListener('click',()=>restartSimulation());
// Switching mode restarts the simulation, so no transaction is left using a feature that just went away.
const modeSel=$('#posMode');
if(modeSel&&CFG){modeSel.value=CFG.getMode();modeSel.addEventListener('change',()=>{const mode=CFG.setMode(modeSel.value);restartSimulation(mode==='connected'?'Connected mode: features PosSim does not support are switched off.':'Demo mode: all features are on.');addLog('POS',mode==='connected'?'Mode set to connected. Features PosSim does not support are switched off; their code is kept.':'Mode set to demo. All features are on.');renderSide();});}
if(window.PosEvents){
  window.PosEvents.installInteractionCapture('regwrap');
  window.PosEvents.installInteractionCapture('chips');
  window.PosEvents.installInteractionCapture('resetBtn');
  window.PosEvents.subscribe(renderEventHistory);
}
const dr=$('#demoRisk');if(dr){PosApi.setDemoRiskResult(dr.value);dr.addEventListener('change',()=>PosApi.setDemoRiskResult(dr.value));}
// The demo RETURNA answer has no effect when PosSim decides.
const syncModeControls=()=>{if(dr)dr.disabled=!!(CFG&&CFG.isConnected());};syncModeControls();
if(modeSel)modeSel.addEventListener('change',syncModeControls);
// Download the last JSON file sent at a tender-amount confirmation, to share with the backend team.
const lastBtn=$('#exportLastPayload');if(lastBtn)lastBtn.addEventListener('click',()=>{const all=PosApi.getSentPayloads();if(!all.length)return toast('Nothing has been sent yet. Confirm a tender amount first.');const p=all[all.length-1].payload;const url=URL.createObjectURL(new Blob([JSON.stringify(p,null,2)],{type:'application/json'}));const a=document.createElement('a');a.href=url;a.download='pos-transaction-'+p.transactionId+'.json';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);});
$('#exportEventHistory').addEventListener('click',()=>window.PosEvents&&window.PosEvents.download());
// Refit the register after the browser window changes size.
window.addEventListener('resize',fit);
// Refresh the clock in the register status bar every fifteen seconds.
setInterval(()=>{const c=$('#clk');if(c)c.textContent=new Date().toLocaleTimeString('en-US',{hour:'numeric',minute:'2-digit'});},15000);
// Paint the initial sale screen after all scripts and markup are available.
render();
})();
