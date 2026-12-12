using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Park.App.Services;
using Park.App.Shell;
using Park.App.Theme;
using Park.Core.Configuration;
using Park.Core.Localization;
using Park.Library;
using Windows.ApplicationModel.DataTransfer;

namespace Park.App.Views;
internal sealed class LocalBackupCatalog:StackPanel
{
    readonly MainWindow owner;readonly TextBlock message=new(){TextWrapping=TextWrapping.Wrap};
    readonly StackPanel rows=new(){Spacing=5};
    readonly ComboBox files=new(){Header=L.Tr("本机备份"),DisplayMemberPath=nameof(LocalBackup.Name),MinWidth=160};
    int revision;bool busy;
    public LocalBackupCatalog(MainWindow window){
        owner=window;Spacing=8;Children.Add(files);
        var path=AppPaths.BackupsDir;
        var copy=ParkKit.TonalButton(L.Tr("复制"),onClick:()=>{var data=new DataPackage();data.SetText(path);Clipboard.SetContent(data);});
        Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(copy,L.Tr("复制")+" · "+L.Tr("备份目录"));
        var loc=new StackPanel{Spacing=6};loc.Children.Add(new TextBlock{Text=L.Tr("备份目录")+" · "+path,TextWrapping=TextWrapping.Wrap,IsTextSelectionEnabled=true});loc.Children.Add(copy);Children.Add(loc);
        var buttons=new StackPanel{Orientation=Orientation.Horizontal,Spacing=5};
        buttons.Children.Add(ParkKit.TonalButton(L.Tr("刷新"),onClick:()=>_=Refresh()));
        buttons.Children.Add(ParkKit.TonalButton(L.Tr("分享"),onClick:()=>_=Act("share")));
        buttons.Children.Add(ParkKit.TonalButton(L.Tr("删除"),onClick:()=>_=Act("delete")));
        buttons.Children.Add(ParkKit.TonalButton(L.Tr("从此备份恢复"),onClick:()=>_=Act("restore")));
        rows.Children.Add(buttons);Children.Add(rows);Children.Add(message);
        Loaded+=(_,_)=>_=Refresh();Unloaded+=(_,_)=>revision++;
    }
    public async Task Refresh(){
        var rev=++revision;var id=(files.SelectedItem as LocalBackup)?.Name;
        try{
            var entries=await Task.Run(()=>LocalBackups.List(AppPaths.BackupsDir));
            if(!IsLoaded||revision!=rev)return;
            files.ItemsSource=entries;files.SelectedItem=entries.FirstOrDefault(f=>f.Name==id)??entries.FirstOrDefault();
        }catch(Exception){if(IsLoaded&&revision==rev)message.Text=L.Tr("加载失败");}
    }
    async Task Act(string kind){
        if(busy||files.SelectedItem is not LocalBackup entry)return;
        busy=true;rows.IsHitTestVisible=false;
        try{
            if(kind=="share"){await owner.ShareFileAsync(LocalBackups.PathFor(AppPaths.BackupsDir,entry));return;}
            if(kind=="restore"){
                if(!await ConfirmRestore(XamlRoot,entry.Name))return;
                await AppHost.Instance.Backups.RestoreAsync(LocalBackups.PathFor(AppPaths.BackupsDir,entry));
                message.Text=L.Tr("恢复完成");
            }else{
                var dialog=new ContentDialog{XamlRoot=XamlRoot,Title=L.Tr("删除备份？"),Content=entry.Name,PrimaryButtonText=L.Tr("删除"),CloseButtonText=L.Tr("取消"),DefaultButton=ContentDialogButton.Close};
                if(await dialog.ShowAsync()!=ContentDialogResult.Primary)return;
                await Task.Run(()=>LocalBackups.Delete(AppPaths.BackupsDir,entry));message.Text="";
            }
            await Refresh();
        }catch(Park.Native.Bindings.StorageException.InvalidBackup){message.Text=L.Tr("备份数据无效");}
        catch(Exception){message.Text=L.Tr("操作失败，请重试");}
        finally{busy=false;rows.IsHitTestVisible=true;}
    }
    internal static async Task<bool> ConfirmRestore(XamlRoot root,string name){
        var prompt=new ContentDialog{XamlRoot=root,Title=L.Tr("恢复备份？"),Content=name+"\n"+L.Tr("备份会与当前数据合并：收藏与进度保留合并规则，设置会被覆盖；如果包含登录与确认状态，也会替换对应站点的当前会话。"),PrimaryButtonText=L.Tr("从此备份恢复"),CloseButtonText=L.Tr("取消"),DefaultButton=ContentDialogButton.Close};
        return await prompt.ShowAsync()==ContentDialogResult.Primary;
    }
}