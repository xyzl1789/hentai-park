using System.Text.Json;
using System.Text.Json.Nodes;
using Park.Core.Configuration;
using Park.Native;
using Park.Native.Bindings;

namespace Park.Library;

/// <summary>浏览已存会话总走临时快照；只有用户明确确认的改动才允许打开持久写句柄。</summary>
public sealed class TavernSessionEditor:IDisposable
{
    readonly string id;readonly AppSettings.PlaybackHistoryScope privacy;
    readonly TavernChat temporary;readonly WindowProgress store;
    public string Document{get;private set;}
    internal TavernSessionEditor(string id,AppSettings.PlaybackHistoryScope privacy,TavernChat temporary,WindowProgress store){
        this.id=id;this.privacy=privacy;this.temporary=temporary;this.store=store;Document=temporary.Document();
    }
    static JsonObject Doc(string text)=>JsonNode.Parse(text)!.AsObject();
    public (string Name,string Description) Persona(){
        var d=Doc(Document);return(d["userName"]?.ToString()??"",d["persona"]?.ToString()??"");
    }
    public string[] Books()=>Doc(Document)["books"]?.Deserialize<string[]>()??[];
    public Task SetBooksAsync(IReadOnlyList<string> expected,IReadOnlyList<string> chosen,CancellationToken ct=default){
        var op=new JsonObject{["action"]="books",["expected"]=JsonSerializer.SerializeToNode(expected),["uids"]=JsonSerializer.SerializeToNode(chosen)};
        return ApplyAsync(chat=>chat.Change(op.ToJsonString()),ct);
    }
    public Task SetPersonaAsync(string expectedName,string expectedDescription,string name,string description,CancellationToken ct=default){
        var op=new JsonObject{["action"]="details",["userName"]=string.IsNullOrWhiteSpace(name)?"User":name.Trim(),["persona"]=description};
        return ApplyAsync(chat=>{var current=Doc(chat.Document());
            if((current["userName"]?.ToString()??"")!=expectedName||(current["persona"]?.ToString()??"")!=expectedDescription)throw new InvalidOperationException("session_changed");
            return chat.Change(op.ToJsonString());},ct);
    }
    async Task ApplyAsync(Func<TavernChat,string> change,CancellationToken ct){
        ct.ThrowIfCancellationRequested();
        Document=privacy.Enabled
            ?await store.ApplySavedTavernChangeAsync(id,act=>AppSettings.Instance.CommitPlaybackIfAllowed(privacy,act),change,ct).ConfigureAwait(false)
            :await Task.Run(()=>{ct.ThrowIfCancellationRequested();return change(temporary);},ct).ConfigureAwait(false);
    }
    public Task<byte[]> ExportAsync(CancellationToken ct)=>privacy.Enabled?store.ExportTavernSessionAsync(id,ct):Task.Run(temporary.ExportSession,ct);
    public void Dispose()=>temporary.Dispose();
}
