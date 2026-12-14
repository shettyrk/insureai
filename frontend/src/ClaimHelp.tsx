import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { download } from "./download";
import { api, get, message, post } from "./api";
import { Form, field } from "./forms";

export function LinkCoverage() {
  const [linked, setLinked] = useState(false);
  const insurers = useQuery<string[]>({queryKey:["coverage-insurers"],queryFn:()=>get("/coverage/insurers")});
  if (insurers.error) return <p role="alert">{message(insurers.error)}</p>;
  if (insurers.isPending) return <p>Checking insurer connections…</p>;
  if (!insurers.data?.length) return <section className="card"><h2>Link an existing policy</h2>
    <p>This workspace has no connected insurers. Ask your insurer for its filing instructions. Any policies already in your workspace appear below.</p></section>;
  if(linked)return <section className="card"><h2>Coverage linked</h2><p role="status">Open the policy below to see its filing instructions and prepare a claim.</p>
    <button className="link" onClick={()=>setLinked(false)}>Link another policy</button></section>;
  return <section className="card"><h2>Link an existing policy</h2>
    <p>Use the single-use policy lookup code supplied by your insurer. Your verified email must match the policyholder’s email.</p>
    <Form fields={[field("insurer","Insurer","text",insurers.data),field("policyNumber","Policy number"),field("consentCode","Insurer lookup code","password")]}
      button="Retrieve my coverage" after={()=>setLinked(true)} submit={v=>post("/coverage/link",v)} />
  </section>;
}

type Deadline={step:string;label:string;dueOn:string;daysRemaining:number;status:"COMPLETE"|"DUE"|"OVERDUE"};
const deadlineBadge={COMPLETE:"success",DUE:"pending",OVERDUE:"rejected"} as const;
function deadlineText(d:Deadline) {
  if(d.status==="COMPLETE")return "Done";
  if(d.status==="OVERDUE")return `Overdue by ${-d.daysRemaining} day${d.daysRemaining===-1?"":"s"}`;
  return d.daysRemaining===0?"Due today":`${d.daysRemaining} day${d.daysRemaining===1?"":"s"} left`;
}

export function FilingDeadlines({deadlines}:{deadlines?:Deadline[]}) {
  if(!deadlines?.length)return null;
  const overdue=deadlines.some(d=>d.status==="OVERDUE");
  return <section aria-label="Insurer deadlines"><h3>Insurer deadlines</h3>
    {overdue && <p className="alert" role="status">A deadline has passed. Contact your insurer now and keep a record of any late-filing explanation.</p>}
    <ul className="deadlines">{deadlines.map(d=><li key={d.step}>
      <span>{d.label} by <strong>{d.dueOn}</strong></span>
      <span className={"status "+deadlineBadge[d.status]}>{deadlineText(d)}</span>
    </li>)}</ul>
    <small>Counted from the incident date using the windows supplied by your insurer. You will get a reminder two days before each open deadline.</small>
  </section>;
}

export function ClaimHelp({id}:{id:string}) {
  const [editing,setEditing]=useState(false);
  const [downloading,setDownloading]=useState(false);
  const [downloadError,setDownloadError]=useState("");
  async function exportSummary() {
    setDownloading(true);
    setDownloadError("");
    try {
      const result=await api.get("/claims/"+id+"/preparation-summary",{responseType:"blob"});
      download(result.data,"claim-preparation-"+id+".txt");
    } catch(error) {
      setDownloadError(message(error));
    } finally {
      setDownloading(false);
    }
  }
  const summary=useQuery({queryKey:["claim-guidance",id],queryFn:()=>get("/claims/"+id+"/summary")});
  if(summary.error)return <p role="alert">{message(summary.error)}</p>;
  if(summary.isPending)return <p>Checking case documents…</p>;
  const data=summary.data;
  if(!Array.isArray(data?.missingDocuments))return null;
  return <section className="card"><h2>Your next steps</h2>
    <FilingDeadlines deadlines={data.deadlines} />
    {data.missingDocuments.length ? <><p>Upload these documents using the listed labels.</p><ul>
      {data.missingDocuments.map((label:string)=><li key={label}>{label}</li>)}</ul></> :
      <p>No outstanding labels on the recorded checklist. Your reviewer can still request more evidence.</p>}
    {data.uploads?.length > 0 && <><h3>Uploaded evidence</h3><ul>{data.uploads.map((file:{id:string;label:string;review:string})=>
      <li key={file.id}><strong>{file.label}</strong> — {file.review}</li>)}</ul></>}
    {data.insurer && <><h3>File with {data.insurer}</h3><p>{data.filingInstructions}</p>
      <small>Insurer instructions from policy version {data.policyVersion}. Opening a case here does not file a claim with the insurer.</small></>}
    {data.insurer && <section>
      <h3>Filing acknowledgement</h3>
      {data.customerReportedFiling && <p>Customer-reported reference <strong>{data.customerReportedFiling.reference}</strong>, filed {data.customerReportedFiling.filedOn}.</p>}
      {editing ? <>
        <Form fields={[
          {...field("reference","Reference from your insurer"),initial:data.customerReportedFiling?.reference},
          {...field("filedOn","Date filed with insurer","date"),initial:data.customerReportedFiling?.filedOn}
        ]} button="Save acknowledgement" submit={v=>api.put("/claims/"+id+"/filing-acknowledgement",v)}
        after={()=>setEditing(false)} />
        <button type="button" className="link" onClick={()=>setEditing(false)}>Cancel</button>
      </> : <button type="button" className="link" onClick={()=>setEditing(true)}>
        {data.customerReportedFiling ? "Correct acknowledgement" : "Record filing with insurer"}
      </button>}
    </section>}
    <button type="button" disabled={downloading} onClick={exportSummary}>
      {downloading ? "Preparing summary…" : "Download preparation summary"}
    </button>
    {downloadError && <p role="alert">{downloadError}</p>}
  </section>;
}
