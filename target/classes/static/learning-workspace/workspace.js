(() => {
  const $ = id => document.getElementById(id);
  const lms = "/api/v1/tenant/lms", crm = "/api/v1/tenant/crm";
  const titles = {learner:"نمای هنرجو",teacher:"نمای مدرس",crm:"پرونده CRM"};
  let view = "learner", mode = "demo", current = null;
  const demo = {
    classId:"class-demo", enrollment:"enrollment-demo", profile:"profile-demo", course:"course-demo",
    title:"طراحی تجربه کاربری", studentName:"آرمان رضایی", status:"ENROLLED",
    lessons:[
      {id:"lesson-1",title:"مبانی تجربه کاربری",chapter:"فصل اول",chapterId:"chapter-1",published:true,body:"آشنایی با مفهوم تجربه کاربری و مراحل طراحی.",completedAt:"2026-12-20"},
      {id:"lesson-2",title:"شناخت کاربر",chapter:"فصل اول",chapterId:"chapter-1",published:true,body:"روش‌های شناخت نیازها و هدف‌های کاربر.",completedAt:null}
    ],
    assignments:[{id:"assignment-1",title:"تحلیل یک محصول",instructions:"یک محصول را تحلیل کنید.",maxScore:20,passScore:12,published:true,attempts:0}],
    media:[], submissions:[], certificates:[], rules:[], chapters:[{id:"chapter-1",title:"فصل اول",position:1}],
    profile:{id:"profile-demo",displayName:"آرمان رضایی",partyType:"STUDENT",partyId:"student-demo",lifecycle:"CUSTOMER"},
    activities:[{type:"CALL",note:"پیگیری وضعیت دوره",occurredAt:"2026-12-21"}],
    followups:[], consents:[], tickets:[], segments:[], enrollments:[{id:"enrollment-demo",title:"طراحی تجربه کاربری",status:"ENROLLED"}]
  };
  function el(tag, text, cls) {
    const node = document.createElement(tag);
    if (text !== undefined && text !== null) node.textContent = String(text);
    if (cls) node.className = cls;
    return node;
  }
  function button(label, action, primary=false) {
    const b = el("button",label,primary?"primary":""); b.type="button";
    b.onclick=()=>run(action); return b;
  }
  function card(title) { const c=el("section",null,"card"); c.append(el("h2",title)); return c; }
  function item(title, detail) {
    const n=el("div",null,"item"); n.append(el("h3",title));
    if(detail) n.append(el("p",detail,"muted")); return n;
  }
  function empty(c) { c.append(el("p","موردی ثبت نشده است.","muted")); }
  function message(text, error=false) { $("notice").textContent=text; $("notice").className=error?"error":""; }
  async function run(action) {
    try { message(""); await action(); } catch(e) { message(e.message || "دریافت اطلاعات انجام نشد.",true); }
  }
  async function request(path, method="GET", body) {
    if(mode==="demo") return demoRequest(path,method,body);
    const options={method, ...(body===undefined?{}:{body:JSON.stringify(body),headers:{"Content-Type":"application/json"}})};
    const response=await (window.platformRequest ? window.platformRequest(path,options) : fetch(path,options));
    if(response && typeof response.json==="function") {
      if(!response.ok) throw Error("درخواست انجام نشد. کد پاسخ "+response.status);
      return response.status===204 ? null : response.json();
    }
    return response;
  }
  function ids() {
    return mode==="demo" ? {classId:demo.classId,enrollment:demo.enrollment,profile:demo.profile.id}
      : {classId:$("class-id").value.trim(),enrollment:$("enrollment-id").value.trim(),profile:$("profile-id").value.trim()};
  }
  function need(value,label) { if(!value) throw Error("شناسه "+label+" را وارد کنید."); return encodeURIComponent(value); }
  function edit(title, fields) {
    return new Promise(resolve=>{
      $("edit-title").textContent=title; $("edit-fields").replaceChildren();
      const controls={};
      fields.forEach(f=>{
        const label=el("label",f.label);
        let input;
        if(f.options) {
          input=el("select"); f.options.forEach(([value,name])=>{const o=el("option",name);o.value=value;input.append(o);});
        } else { input=el(f.type==="textarea"?"textarea":"input"); if(f.type!=="textarea") input.type=f.type||"text"; }
        if(f.value!==undefined) input.value=f.value;
        input.required=f.required!==false; if(f.type==="number") {input.min="0";input.step="0.01";}
        label.append(input); $("edit-fields").append(label); controls[f.key]=input;
      });
      const dialog=$("editor"), form=$("edit-form");
      const finish=value=>{form.onsubmit=null;dialog.oncancel=null;$("cancel").onclick=null;dialog.close();resolve(value);};
      form.onsubmit=e=>{e.preventDefault(); const data={};Object.entries(controls).forEach(([k,v])=>data[k]=v.value);finish(data);};
      $("cancel").onclick=()=>finish(null); dialog.oncancel=e=>{e.preventDefault();finish(null);}; dialog.showModal();
    });
  }
  const field=(key,label,type="text",extra={})=>({key,label,type,...extra});
  const select=(key,label,options)=>({key,label,options});
  async function mutate(title, fields, path, transform=x=>x) {
    const values=await edit(title,fields); if(!values) return;
    await request(path,"POST",transform(values)); await render(); message("ثبت انجام شد.");
  }
  function actions(node,...buttons) {const a=el("div",null,"actions");a.append(...buttons);node.append(a);}
  async function learner() {
    const i=ids(), c=need(i.classId,"کلاس"), e=need(i.enrollment,"ثبت‌نام");
    const data=await request(lms+"/workspace/classes/"+c+"/enrollments/"+e); current=data;
    const top=card(data.title); top.append(el("p",data.studentName+" · "+data.status,"muted"));
    const lessons=data.lessons||[], done=lessons.filter(x=>x.completedAt).length;
    top.append(el("strong","پیشرفت درس‌ها "+done+" از "+lessons.length));
    const bar=el("div",null,"bar"), fill=el("span");fill.style.width=(lessons.length?100*done/lessons.length:0)+"%";bar.append(fill);top.append(bar);
    const grid=el("div",null,"grid"), list=card("درس‌ها");
    if(!lessons.length) empty(list);
    lessons.forEach(x=>{
      const n=item(x.title,x.chapter+" · "+(x.completedAt?"تکمیل‌شده":"در انتظار"));
      n.append(el("p",x.body));
      (data.media||[]).filter(m=>m.lessonId===x.id).forEach(m=>actions(n,button(m.title,async()=>{
        if(!window.platformMedia) throw Error("نمایش رسانه به سرویس رسانه میزبان متصل نشده است.");
        const media=await window.platformMedia(m.assetReference,m.type);
        if(media instanceof Node) n.append(media);
      })));
      if(!x.completedAt) actions(n,button("ثبت تکمیل",async()=>{
        await request(lms+"/classes/"+c+"/enrollments/"+e+"/lessons/"+encodeURIComponent(x.id)+"/complete","POST");await render();
      })); list.append(n);
    });
    const assignments=card("تکالیف");
    if(!(data.assignments||[]).length) empty(assignments);
    (data.assignments||[]).forEach(x=>{
      const n=item(x.title,x.instructions+" · نمره قبولی "+x.passScore+" از "+x.maxScore);
      actions(n,button("ثبت پاسخ",()=>mutate("ثبت پاسخ",[field("body","متن پاسخ","textarea")],
        lms+"/classes/"+c+"/enrollments/"+e+"/assignments/"+encodeURIComponent(x.id)+"/submissions")));
      assignments.append(n);
    });
    const cert=card("گواهی"); const certs=await request(lms+"/assessment/certificates/"+e);
    if(!certs.length) empty(cert); certs.forEach(x=>cert.append(item(x.courseTitle,x.status+" · "+x.id)));
    actions(cert,button("درخواست صدور",async()=>{await request(lms+"/classes/"+c+"/enrollments/"+e+"/certificates","POST");await render();}));
    grid.append(list,assignments,cert); $("content").append(top,grid);
  }
  async function teacher() {
    const i=ids(), c=need(i.classId,"کلاس");
    const data=await request(lms+"/workspace/classes/"+c); current=data;
    const course=encodeURIComponent(data.courseId), top=card(data.title);
    top.append(el("p","وضعیت کلاس "+data.status,"muted"));
    actions(top,button("تعریف تکلیف",()=>mutate("تعریف تکلیف",[
      field("title","عنوان"),field("instructions","شرح","textarea"),field("maxScore","نمره کل","number"),field("passScore","نمره قبولی","number"),
      field("dueAt","مهلت","datetime-local",{required:false})],lms+"/assessment/courses/"+course+"/assignments",
      v=>({...v,maxScore:Number(v.maxScore),passScore:Number(v.passScore),dueAt:v.dueAt?new Date(v.dueAt).toISOString():null})),true),
      button("قاعده گواهی",()=>mutate("قاعده صدور",[select("rule","شرط",[["both","درس و تکلیف"],["lessons","همه درس‌ها"],["assignments","همه تکالیف"]])],
        lms+"/assessment/courses/"+course+"/rules",v=>({requireLessons:v.rule!=="assignments",requireAssignments:v.rule!=="lessons"}))));
    const roster=card("هنرجویان کلاس");
    if(!(data.roster||[]).length) empty(roster);
    (data.roster||[]).forEach(x=>{
      const n=item(x.studentName,x.status+" · درس تکمیل‌شده "+x.completedLessons);
      actions(n,button("پاسخ‌ها و نمره",()=>submissions(x.enrollmentId))); roster.append(n);
    });
    const assignments=card("تکالیف دوره");
    const list=await request(lms+"/assessment/assignments/"+course);
    if(!list.length) empty(assignments);
    list.forEach(x=>{const n=item(x.title,x.published?"منتشرشده":"پیش‌نویس");
      if(!x.published) actions(n,button("انتشار",async()=>{await request(lms+"/assessment/assignments/"+encodeURIComponent(x.id)+"/publish","POST");await render();}));
      assignments.append(n);
    });
    const curriculum=card("محتوای دوره");
    actions(curriculum,button("فصل جدید",()=>mutate("فصل جدید",[field("title","عنوان"),field("position","ترتیب","number")],
      lms+"/courses/"+course+"/chapters",v=>({...v,position:Number(v.position)}))));
    const chapters=await request(lms+"/chapters/"+course);
    if(!chapters.length) empty(curriculum);
    for(const ch of chapters) {
      const n=item(ch.title,"فصل "+ch.position);
      actions(n,button("درس جدید",()=>mutate("درس جدید",[field("title","عنوان"),field("body","متن","textarea"),field("position","ترتیب","number"),
        field("availableAt","زمان انتشار","datetime-local",{required:false})],lms+"/chapters/"+encodeURIComponent(ch.id)+"/lessons",
        v=>({...v,position:Number(v.position),availableAt:v.availableAt?new Date(v.availableAt).toISOString():null}))));
      const lessons=await request(lms+"/lessons/"+encodeURIComponent(ch.id));
      lessons.forEach(x=>{
        const row=item(x.title,x.published?"منتشرشده":"پیش‌نویس");
        if(!x.published) actions(row,
          button("انتشار",async()=>{await request(lms+"/lessons/"+encodeURIComponent(x.id)+"/publish","POST");await render();}),
          button("پیوست رسانه",()=>mutate("ارجاع رسانه",[select("type","نوع",[["FILE","فایل"],["VIDEO","ویدئو"]]),field("assetReference","شناسه دارایی"),field("title","عنوان")],
            lms+"/lessons/"+encodeURIComponent(x.id)+"/media")));
        n.append(row);
      });
      curriculum.append(n);
    }
    const grid=el("div",null,"grid");grid.append(roster,assignments,curriculum);$("content").append(top,grid);
  }
  async function submissions(enrollment) {
    const e=need(enrollment,"ثبت‌نام"), list=await request(lms+"/assessment/submissions/"+e);
    $("content").replaceChildren();const c=card("پاسخ‌های هنرجو");
    actions(c,button("بازگشت به کلاس",render));if(!list.length) empty(c);
    list.forEach(x=>{
      const n=item("پاسخ شماره "+x.attempt,x.body);
      actions(n,button("ثبت نمره",()=>mutate("نمره‌دهی",[field("score","نمره","number"),field("feedback","بازخورد","textarea",{required:false})],
        lms+"/assessment/submissions/"+encodeURIComponent(x.id)+"/grades",v=>({score:Number(v.score),feedback:v.feedback||null}))));
      c.append(n);
    }); $("content").append(c);
  }
  async function crmView() {
    const p=need(ids().profile,"پرونده CRM"), base=crm+"/profiles/"+p;
    const data=await request(base+"/overview"); current=data;
    const top=card(data.profile.displayName);top.append(el("span",data.profile.lifecycle,"chip"));
    actions(top,button("ثبت تعامل",()=>mutate("تعامل جدید",[select("type","نوع",[["CALL","تماس"],["MEETING","جلسه"],["MESSAGE","پیام"],["NOTE","یادداشت"]]),field("note","شرح","textarea")],base+"/activities"),true),
      button("پیگیری جدید",()=>mutate("پیگیری",[field("title","عنوان"),field("dueAt","سررسید","datetime-local")],base+"/followups",v=>({...v,dueAt:new Date(v.dueAt).toISOString()}))),
      button("تیکت جدید",()=>mutate("تیکت",[field("subject","موضوع"),field("description","شرح","textarea")],base+"/tickets")),
      button("ثبت رضایت",()=>mutate("رضایت ارتباطی",[select("channel","کانال",[["SMS","پیامک"],["EMAIL","ایمیل"],["PHONE","تلفن"]]),field("purpose","هدف"),
        select("granted","وضعیت",[["yes","موافق"],["no","پس‌گرفته‌شده"]]),field("evidence","شرح ثبت")],base+"/consents",v=>({...v,granted:v.granted==="yes"}))));
    const grid=el("div",null,"grid"), sections=[["activities","تعاملات",x=>[x.type,x.note]],["followups","پیگیری‌ها",x=>[x.title,x.status]],
      ["tickets","تیکت‌ها",x=>[x.subject,x.status]],["consents","رضایت ارتباطی",x=>[x.channel+" · "+x.purpose,x.granted?"موافق":"پس‌گرفته‌شده"]],
      ["enrollments","ثبت‌نام‌ها",x=>[x.title,x.status]],["salesOrders","سفارش‌های فروش",x=>[x.id,x.status+" · "+x.total+" "+x.currency]],
      ["purchaseOrders","خریدها",x=>[x.id,x.status]],["obligations","تعهدات",x=>[x.direction,x.amount+" "+x.currency]],
      ["payments","پرداخت‌ها",x=>[x.direction,x.amount+" "+x.currency]]];
    sections.forEach(([key,title,format])=>{
      if(!(key in data)) return;const c=card(title), items=data[key]||[];if(!items.length) empty(c);
      items.forEach(x=>{const [a,b]=format(x), n=item(a,b);
        if(key==="followups"&&x.status==="OPEN") actions(n,button("انجام شد",async()=>{await request(crm+"/followups/"+encodeURIComponent(x.id)+"/complete","POST");await render();}));
        if(key==="tickets"&&x.status==="OPEN") actions(n,button("بستن",async()=>{await request(crm+"/tickets/"+encodeURIComponent(x.id)+"/close","POST");await render();}));
        c.append(n);});grid.append(c);
    });$("content").append(top,grid);
  }
  async function render() {
    $("content").replaceChildren();$("heading").textContent=titles[view];
    document.querySelectorAll("[data-view]").forEach(b=>b.classList.toggle("selected",b.dataset.view===view));
    document.querySelectorAll(".live-field").forEach(n=>n.hidden=mode!=="live");
    $("mode").textContent=mode==="demo"?"داده نمونه":"API پروژه";
    if(view==="learner") await learner();else if(view==="teacher") await teacher();else await crmView();
  }
  document.querySelectorAll("[data-view]").forEach(b=>b.onclick=()=>run(async()=>{view=b.dataset.view;await render();}));
  $("data-mode").onchange=()=>run(async()=>{mode=$("data-mode").value;await render();});
  $("reload").onclick=()=>run(render);

  function demoRequest(path,method,body={}) {
    if(method==="GET") {
      if(path.includes("/workspace/classes/")&&path.includes("/enrollments/")) return {...demo,lessons:demo.lessons.filter(x=>x.published),assignments:demo.assignments.filter(x=>x.published)};
      if(path.includes("/workspace/classes/")) return {...demo,courseId:demo.course,roster:[{enrollmentId:demo.enrollment,studentName:demo.studentName,status:demo.status,completedLessons:demo.lessons.filter(x=>x.completedAt).length}]};
      if(path.includes("/lms/chapters/")) return demo.lessons.map(x=>({...x,published:true}));
      if(path.includes("/lms/lessons/")) return demo.lessons.filter(x=>x.chapterId===path.split("/").pop());
      if(path.includes("/lms/")&&path.includes("/chapters/")) return demo.chapters;
      if(path.includes("/assessment/assignments/")) return demo.assignments;
      if(path.includes("/assessment/submissions/")) return demo.submissions;
      if(path.includes("/assessment/certificates/")) return demo.certificates;
      if(path.endsWith("/overview")) return {...demo,profile:demo.profile};
    }
    if(method==="POST") {
      const id="demo-"+(Date.now())+"-"+Math.floor(Math.random()*10000);
      if(path.endsWith("/complete")&&path.includes("/lessons/")) {
        const x=demo.lessons.find(x=>path.includes("/"+x.id+"/"));if(x)x.completedAt=new Date().toISOString();
      } else if(path.endsWith("/chapters")) demo.chapters.push({...body,id});
      else if(path.endsWith("/lessons")) demo.lessons.push({...body,id,chapter:"فصل",chapterId:path.split("/").slice(-2,-1)[0],published:false});
      else if(path.endsWith("/media")) demo.media.push({...body,id,lessonId:path.split("/").slice(-2,-1)[0]});
      else if(path.endsWith("/assignments")) demo.assignments.push({...body,id,published:false,attempts:0});
      else if(path.endsWith("/publish")) {const x=[...demo.assignments,...demo.lessons].find(x=>path.includes("/"+x.id+"/"));if(x)x.published=true;}
      else if(path.endsWith("/submissions")) demo.submissions.push({...body,id,attempt:demo.submissions.length+1});
      else if(path.endsWith("/grades")) demo.grades=[...(demo.grades||[]),{...body,id}];
      else if(path.endsWith("/rules")) demo.rules.push(body);
      else if(path.endsWith("/certificates")) {
        if(!demo.rules.length) throw Error("ابتدا قاعده گواهی را تعریف کنید.");
        const r=demo.rules[demo.rules.length-1];
        if(r.requireLessons&&demo.lessons.some(x=>!x.completedAt)) throw Error("درس‌ها کامل نشده‌اند.");
        if(r.requireAssignments&&!demo.grades?.some(x=>Number(x.score)>=12)) throw Error("تکلیف قبول‌شده ثبت نشده است.");
        if(!demo.certificates.length) demo.certificates.push({id,courseTitle:demo.title,status:"ISSUED"});
      } else if(path.endsWith("/activities")) demo.activities.unshift({...body,id,occurredAt:new Date().toISOString()});
      else if(path.endsWith("/followups")) demo.followups.push({...body,id,status:"OPEN"});
      else if(path.endsWith("/tickets")) demo.tickets.push({...body,id,status:"OPEN"});
      else if(path.endsWith("/consents")) demo.consents.unshift({...body,id});
      else if(path.endsWith("/close")) {const x=demo.tickets.find(x=>path.includes("/"+x.id+"/"));if(x)x.status="CLOSED";}
      else if(path.includes("/followups/")&&path.endsWith("/complete")) {const x=demo.followups.find(x=>path.includes("/"+x.id+"/"));if(x)x.status="DONE";}
      return {id};
    }
    return [];
  }
  run(render);
})();
