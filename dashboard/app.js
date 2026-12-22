const endpoint = document.querySelector("#endpoint");
const statusEl = document.querySelector("#status");
const resultEl = document.querySelector("#result");
const dohEl = document.querySelector("#doh");
function baseUrl(){return endpoint.value.trim().replace(/\\/+$/, "");}
endpoint.addEventListener("input",()=>{dohEl.textContent=(baseUrl()||"https://YOUR-WORKER.workers.dev")+"/dns-query";});
document.querySelector("#check").addEventListener("click",async()=>{
  const base=baseUrl();
  if(!base){resultEl.textContent="Please enter your Worker URL.";return;}
  statusEl.textContent="Checking…";statusEl.className="status unknown";
  try{
    const response=await fetch(base+"/health");
    const data=await response.json();
    if(!response.ok||!data.ok)throw new Error("Health check failed");
    statusEl.textContent="Online";statusEl.className="status ok";
    resultEl.textContent="Connected successfully · "+data.service+" · v"+data.version;
  }catch(error){
    statusEl.textContent="Unavailable";statusEl.className="status bad";
    resultEl.textContent="Could not reach the health endpoint. Check the URL, deployment, and browser CORS/network settings.";
  }
});
document.querySelector("#copy").addEventListener("click",async()=>{
  const value=(baseUrl()||"https://YOUR-WORKER.workers.dev")+"/dns-query";
  try{await navigator.clipboard.writeText(value);resultEl.textContent="DoH endpoint copied.";}
  catch{resultEl.textContent="Clipboard unavailable. Select and copy the endpoint shown above.";}
});