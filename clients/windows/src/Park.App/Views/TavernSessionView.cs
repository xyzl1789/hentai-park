using System.Text.Json;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Park.App.Interop;
using Park.App.Shell;
using Park.Core.Localization;
using Park.Library;
using Windows.Storage.Pickers;
using WinRT.Interop;

namespace Park.App.Views;

internal static class TavernSessionView
{
    private sealed record Message(string Sender,string Content);
    public static async Task ShowAsync(ParkDatabase db,string id,string title,MainWindow window,XamlRoot root,CancellationToken ct)
    {
        // 以只读/临时句柄加载；即使旧会话含中断的回复，查看不会改写历史。
        using var editor=await db.OpenTavernSessionEditorAsync(id,ct);
        int lastIndex=0;
        while(true){
        ct.ThrowIfCancellationRequested();using var doc=JsonDocument.Parse(editor.Document);
        var data=doc.RootElement;
        if(data.GetProperty("id").GetString()!=id)throw new InvalidDataException();
        static string Str(JsonElement o,string k)=>o.TryGetProperty(k,out var x)&&x.ValueKind==JsonValueKind.String?x.GetString()??"":"";
        var messages=data.GetProperty("messages").EnumerateArray().Select(x=>{
            var label=Str(x,"name");return new Message(label.Length==0?Str(x,"role"):label,Str(x,"content"));}).ToArray();
        var pane=new StackPanel{Spacing=8};var list=new ListView{ItemsSource=messages,DisplayMemberPath=nameof(Message.Sender),MaxHeight=200};
        var text=new TextBlock{TextWrapping=TextWrapping.Wrap,IsTextSelectionEnabled=true};
        list.SelectionChanged+=(_,_)=>text.Text=(list.SelectedItem as Message)?.Content??"";
        pane.Children.Add(list);pane.Children.Add(new ScrollViewer{Content=text,MaxHeight=220});if(messages.Length>0)list.SelectedIndex=Math.Clamp(lastIndex,0,messages.Length-1);
        var draft=Str(data,"inputDraft");
        if(draft.Length>0)pane.Children.Add(new TextBox{Header=L.Tr("草稿"),Text=draft,IsReadOnly=true,MaxHeight=100,TextWrapping=TextWrapping.Wrap});
        var dialog=new ContentDialog{XamlRoot=root,Title=title,Content=pane,CloseButtonText=L.Tr("完成"),SecondaryButtonText=L.Tr("导出会话")};
        string? command=null;var actions=new StackPanel{Orientation=Orientation.Horizontal,Spacing=6};pane.Children.Add(actions);
        foreach(var label in new[]{"用户人格","关联世界书"}){
            var button=new Button{Content=L.Tr(label)};button.Click+=(_,_)=>{command=label;dialog.Hide();};actions.Children.Add(button);
        }
        var result=await dialog.ShowAsync();ct.ThrowIfCancellationRequested();lastIndex=list.SelectedIndex;
        if(command=="用户人格"){await TavernSessionOptionsView.Persona(editor,root,ct);continue;}
        if(command=="关联世界书"){await TavernSessionOptionsView.Books(db,editor,window,root,ct);continue;}
        if(result!=ContentDialogResult.Secondary)return;
        ct.ThrowIfCancellationRequested();var bytes=await editor.ExportAsync(ct);ct.ThrowIfCancellationRequested();
        var picker=new FileSavePicker{SuggestedFileName="conversation"};
        picker.FileTypeChoices.Add("JSON",[".json"]);InitializeWithWindow.Initialize(picker,NativeWindowHelper.GetHwnd(window));
        var dest=await picker.PickSaveFileAsync();ct.ThrowIfCancellationRequested();if(dest==null)return;
        using var tx=await dest.OpenTransactedWriteAsync();using var stream=tx.Stream.AsStreamForWrite();
        stream.SetLength(0);await stream.WriteAsync(bytes,ct);await stream.FlushAsync(ct);ct.ThrowIfCancellationRequested();await tx.CommitAsync();return;
        }
    }
}