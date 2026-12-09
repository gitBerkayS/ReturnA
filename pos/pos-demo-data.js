(function(){
'use strict';
// Sample item catalogue used by both normal sales and return item scans.
const ITEMS={
  '1003':{no:1003,name:'Smartphone S1',price:699.03},
  '1004':{no:1004,name:'Tablet 16 GB',price:899.50},
  '1005':{no:1005,name:'Smart TV 42 in',price:379.83},
  '1006':{no:1006,name:'Phone Case',price:24.99}
};
// Demo customer profiles and histories used by the local customer lookup.
const CUSTOMERS=[
  {id:'C0104-0007',first:'Mara',last:'Quillen',company:'',phone:'515-555-0143',address:'418 Harlan Street',city:'Ames',state:'IA',postal:'50010',since:'11/19/2015',history:[1005],
   activity:[['Nov 19','Mara bought 1 item for a total of $410.22',['(1) Smart TV 42 in']]]},
  {id:'C0104-0016',first:'Mara',last:'Quillen',company:'Northfield Dental',phone:'515-555-0188',address:'72 Corporate Drive',city:'Albion',state:'IA',postal:'50005',since:'02/05/2016',history:[1004],
   activity:[['Oct 9','Mara bought 1 item for a total of $971.46',['(1) Tablet 16 GB']],['Sep 22','Mara returned 1 item for a total of $64.80',['(1) Phone case']],['Sep 3','Mara bought 3 items for a total of $162.00',['(2) Screen protector','(1) Charging cable']]]},
  {id:'C0104-0021',first:'Dev',last:'Okafor',company:'',phone:'515-555-0127',address:'9 Birch Lane',city:'Des Moines',state:'IA',postal:'50309',since:'08/14/2016',history:[],
   activity:[['Oct 2','Dev bought 2 items for a total of $54.00',['(2) Screen protector']]]},
  {id:'C0204-0003',first:'Priya',last:'Nair',company:'',phone:'604-555-0170',address:'1450 Kingsway',city:'Burnaby',state:'BC',postal:'V5H 4M1',country:'CA',since:'03/02/2016',history:[],activity:[['Sep 14','Priya bought 1 item for a total of $39.99',['(1) Charging cable']]]}
];
// Demo register employees used by the sign-on and commissioned-associate flow.
const EMPLOYEES=[
  {id:'100',name:'John Smith',password:'demo1234'},
  {id:'101',name:'Shree Sakthi',password:'demo1234'},
  {id:'102',name:'Joe Smith',password:'demo1234'},
  {id:'200',name:'Jean Gagnon',password:'demo1234',role:'manager'},
  {id:'201',name:'Marie Dubois',password:'demo1234',role:'manager'},
  {id:'210',name:'Simon Johnson',password:'demo1234'},
  {id:'211',name:'Sarah Brown',password:'demo1234'},
  {id:'104',name:'Sam Rivera',password:'demo1234'}
];
// Return reason codes, matching the backend's reasonCode values (code, label).
const REASONS=[['DEFECTIVE','Defective'],['CHANGED_MIND','Changed mind'],['WRONG_ITEM','Wrong item'],['DAMAGED','Damaged']];
// Sample reason codes for the till and line-change screens. These stand in for the database reason tables.
const VOID_REASONS=[['CASHIER_ERROR','Cashier error'],['CUSTOMER_CHANGED_MIND','Customer changed mind'],['PRICE_DISPUTE','Price dispute'],['DAMAGED','Item damaged']];
const PRICE_REASONS=[['PRICE_MATCH','Price match'],['DAMAGED','Damaged item'],['WRONG_TAG','Wrong shelf tag'],['MANAGER_DISCRETION','Store discretion']];
const DISCOUNT_REASONS=[['DISC_DAMAGED','Damaged item'],['DISC_PRICE_MATCH','Price match'],['DISC_SERVICE','Customer service'],['DISC_OTHER','Other']];
// Condition of the returned item, recorded after the reason code. Matches the backend's condition values.
const ITEM_CONDITIONS=[['NEW','New / Unopened'],['OPENED','Opened'],['DAMAGED','Damaged'],['USED','Used']];
const POST_VOID_REASONS=[['PV1','Cashier error'],['PV2','Customer changed mind'],['PV3','Wrong tender']];
const NO_SALE_REASONS=[['NS1','Make change'],['NS2','Check drawer'],['NS3','Other']];
const PAID_OUT_REASONS=[['PO1','Office supplies'],['PO2','Postage'],['PO3','Cleaning supplies']];
// Tender options, matching the backend's tender types (CASH, ORIGINAL_CARD, STORE_CREDIT).
const TENDERS=['Cash','Original Card','Store Credit'];
const TENDER_CODES={'Cash':'CASH','Original Card':'ORIGINAL_CARD','Store Credit':'STORE_CREDIT'};
// Customer search fields and country-specific labels/options for address fields.
const FIELDS=[['phone','Phone #'],['last','Last Name'],['first','First Name'],['city','City'],['state','State'],['postal','Postal Code'],['loyalty','Loyalty #'],['custno','Customer #']];
// Turn compact comma-separated region lists into option code/name pairs.
const ps=str=>str.split(',').map(s=>[s.slice(0,2),s.slice(3)]);
const COUNTRIES={
  US:{label:'US - United States',name:'United States',stateLabel:'State',postalLabel:'Postal Code',states:ps('AL Alabama,AK Alaska,AZ Arizona,AR Arkansas,CA California,CO Colorado,CT Connecticut,DE Delaware,FL Florida,GA Georgia,HI Hawaii,ID Idaho,IL Illinois,IN Indiana,IA Iowa,KS Kansas,KY Kentucky,LA Louisiana,ME Maine,MD Maryland,MA Massachusetts,MI Michigan,MN Minnesota,MS Mississippi,MO Missouri,MT Montana,NE Nebraska,NV Nevada,NH New Hampshire,NJ New Jersey,NM New Mexico,NY New York,NC North Carolina,ND North Dakota,OH Ohio,OK Oklahoma,OR Oregon,PA Pennsylvania,RI Rhode Island,SC South Carolina,SD South Dakota,TN Tennessee,TX Texas,UT Utah,VT Vermont,VA Virginia,WA Washington,WV West Virginia,WI Wisconsin,WY Wyoming')},
  CA:{label:'CA - Canada',name:'Canada',stateLabel:'Province',postalLabel:'Postal Code',states:ps('AB Alberta,BC British Columbia,MB Manitoba,NB New Brunswick,NL Newfoundland and Labrador,NS Nova Scotia,NT Northwest Territories,NU Nunavut,ON Ontario,PE Prince Edward Island,QC Quebec,SK Saskatchewan,YT Yukon')},
  GB:{label:'GB - United Kingdom',name:'United Kingdom',stateLabel:'County',postalLabel:'Postcode',states:null}
};
// Returns older than this sample window require the demo manager override.
const WINDOW=30;
// Create fresh sample receipts with their standard store, register, and barcode values.
function makeSales(){return [
  {no:'100412',cust:'C0104-0016',daysAgo:8,tender:'Cash',lines:[{no:1004,name:'Tablet 16 GB',qty:1,paid:899.50,returned:0,serial:'SN-T16-30518'},{no:1006,name:'Phone Case',qty:2,paid:24.99,returned:0}]},
  {no:'100388',cust:'C0104-0007',daysAgo:21,tender:'Card',cardLast:'4242',lines:[{no:1005,name:'Smart TV 42 in',qty:1,paid:379.83,returned:0,serial:'SN-TV42-90113'}]},
  {no:'100355',cust:'C0104-0016',daysAgo:26,tender:'Cash',lines:[{no:1003,name:'Smartphone S1',qty:1,paid:699.03,returned:1,serial:'SN-S1-77421'}]},
  {no:'100297',cust:'C0104-0021',daysAgo:52,tender:'Cash',lines:[{no:1006,name:'Phone Case',qty:2,paid:24.99,returned:0}]},
  {no:'100430',cust:'C0104-0021',daysAgo:3,tender:'Card',cardLast:'1881',lines:[{no:1003,name:'Smartphone S1',qty:1,paid:699.03,returned:0,serial:'SN-S1-55902'}]}
].map(s=>Object.assign({store:'104',reg:'1',barcode:'T1041'+s.no},s));}
// Keep sales mutable so completed returns can update quantities during this session.
let SALES=makeSales();
// Expose demo fixtures and reset access without coupling the UI to storage details.
window.PosDemoData=Object.freeze({ITEMS,CUSTOMERS,EMPLOYEES,REASONS,TENDERS,TENDER_CODES,VOID_REASONS,PRICE_REASONS,DISCOUNT_REASONS,POST_VOID_REASONS,NO_SALE_REASONS,PAID_OUT_REASONS,ITEM_CONDITIONS,FIELDS,COUNTRIES,WINDOW,getSales:()=>SALES,resetSales:()=>{SALES=makeSales();return SALES;}});
})();
