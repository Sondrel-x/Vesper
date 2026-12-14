#pragma once
#import <WebKit/WebKit.h>
#import "VesperProfileSeed.h"
#import <CommonCrypto/CommonDigest.h>

@interface VesperContent : UIViewController<WKScriptMessageHandler, WKNavigationDelegate, UIDocumentPickerDelegate>
@property(nonatomic,copy) NSString *root, *profileName, *game, *importFolder;
@property(nonatomic,strong) NSNumber *importRequest;
@property(nonatomic,strong) WKWebView *web;
@property(nonatomic,strong) dispatch_queue_t work;
@end

#ifdef VESPER_CONTENT_IMPLEMENTATION
@implementation VesperContent
- (void)viewDidLoad {
    [super viewDidLoad];
    self.title=self.profileName.length ? self.profileName : @"Profile content";
    self.view.backgroundColor=[UIColor colorWithRed:0.06 green:0.10 blue:0.11 alpha:1];
    self.work=dispatch_queue_create("dev.sondrel.vesper.profile", DISPATCH_QUEUE_SERIAL);
    WKWebViewConfiguration *configuration=[WKWebViewConfiguration new];
    [configuration.userContentController addScriptMessageHandler:self name:@"vesper"];
    self.web=[[WKWebView alloc] initWithFrame:CGRectZero configuration:configuration];
    self.web.navigationDelegate=self;
    self.web.opaque=NO;
    self.web.backgroundColor=[UIColor colorWithRed:0.06 green:0.10 blue:0.11 alpha:1];
    self.view=self.web;
    NSURL *html=[NSBundle.mainBundle URLForResource:@"vesper-content" withExtension:@"html"];
    NSString *page=[NSString stringWithContentsOfURL:html encoding:NSUTF8StringEncoding error:nil];
    [self.web loadHTMLString:page baseURL:[NSURL URLWithString:@"https://vesper.invalid/"]];
}
- (void)viewDidDisappear:(BOOL)animated {
    [super viewDidDisappear:animated];
    if(self.isMovingFromParentViewController || self.navigationController.isBeingDismissed)
        [self.web.configuration.userContentController removeScriptMessageHandlerForName:@"vesper"];
}
- (void)webView:(WKWebView *)view decidePolicyForNavigationAction:(WKNavigationAction *)action decisionHandler:(void (^)(WKNavigationActionPolicy))decision {
    NSString *url=action.request.URL.absoluteString;
    decision(([url isEqualToString:@"about:blank"]||[url isEqualToString:@"https://vesper.invalid/"]) ? WKNavigationActionPolicyAllow : WKNavigationActionPolicyCancel);
}
- (id)performRequest:(NSDictionary *)m error:(NSError **)error {
    NSFileManager *fm=NSFileManager.defaultManager;
    NSString *op=m[@"action"], *folder=m[@"folder"];
    if ([op isEqual:@"theme"]) {
        NSString *palette=m[@"palette"];
        if (![palette isKindOfClass:NSString.class] || palette.length!=39 || [palette rangeOfString:@"^#[0-9a-fA-F]{6}(,#[0-9a-fA-F]{6}){4}$" options:NSRegularExpressionSearch].location==NSNotFound) return nil;
        [NSUserDefaults.standardUserDefaults setObject:palette forKey:@"VesperPalette"];
        return @YES;
    }
    if ([op isEqual:@"profile"] && [self.game isEqual:@"1.21.11"] && !VesperSeed(self.root,error)) return nil;
    if ([op isEqual:@"profile"]) return @{@"name":self.profileName,@"game":self.game,@"palette":([NSUserDefaults.standardUserDefaults stringForKey:@"VesperPalette"] ?: @"")};
    if (![@[@"mods",@"resourcepacks"] containsObject:folder]) return nil;
    NSString *root=self.root.stringByResolvingSymlinksInPath.stringByStandardizingPath;
    NSString *dir=[root stringByAppendingPathComponent:folder];
    if (![dir.stringByResolvingSymlinksInPath isEqual:dir] || ![fm createDirectoryAtPath:dir withIntermediateDirectories:YES attributes:nil error:error]) return nil;
    NSString *ext=[folder isEqual:@"mods"]?@".jar":@".zip";
    NSString *off=[ext stringByAppendingString:@".disabled"];
    NSString *library=[root stringByAppendingPathComponent:@"vesper-library"];
    if ([op isEqual:@"builtins"]) {
        NSMutableDictionary *catalog=[NSMutableDictionary dictionary];
        for (NSString *key in @[@"catalog",@"dependencies"]) {
            NSString *path=[library stringByAppendingPathComponent:[key stringByAppendingString:@".properties"]];
            NSString *data=[NSString stringWithContentsOfFile:path encoding:NSUTF8StringEncoding error:nil];
            for (NSString *line in [data componentsSeparatedByString:@"\n"]) {
                NSRange eq=[line rangeOfString:@"="];if(eq.location==NSNotFound)continue;
                NSString *slug=[line substringToIndex:eq.location];
                if(!catalog[slug])catalog[slug]=[NSMutableDictionary dictionary];
                catalog[slug][[key isEqual:@"catalog"]?@"file":@"deps"]=[line substringFromIndex:NSMaxRange(eq)];
            }
        }
        return catalog;
    }
    if ([op isEqual:@"list"]) {
        NSArray *files=[fm contentsOfDirectoryAtPath:dir error:error]; if (!files) return nil;
        NSMutableArray *rows=[NSMutableArray array];
        for(NSString *n in files) if([n hasSuffix:ext]||[n hasSuffix:off]) [rows addObject:n];
        return rows;
    }
    NSString *n=m[@"name"];
    if (![n isKindOfClass:NSString.class] || [n hasPrefix:@"."] || ![n isEqual:n.lastPathComponent] || (![n hasSuffix:ext] && ![n hasSuffix:off])) return nil;
    NSString *target=[dir stringByAppendingPathComponent:n];
    if (![target.stringByResolvingSymlinksInPath isEqual:target]) return nil;
    NSString *base=[n hasSuffix:off]?n.stringByDeletingPathExtension:n;
    NSString *marker=[dir stringByAppendingPathComponent:[base stringByAppendingString:@".removed"]];
    if ([op isEqual:@"enableBundled"]) {
        NSString *src=[library stringByAppendingPathComponent:n];
        if (![folder isEqual:@"mods"]||![n hasSuffix:@".jar"]||![src.stringByResolvingSymlinksInPath isEqual:src]||[fm fileExistsAtPath:target]) return nil;
        NSData *data=[NSData dataWithContentsOfFile:src options:NSDataReadingMappedIfSafe error:error];
        if (!data || ![data writeToFile:target options:NSDataWritingAtomic error:error]) return nil;
        [fm removeItemAtPath:marker error:nil];
    } else if ([op isEqual:@"remove"]) {
        if (![[NSData data] writeToFile:marker options:NSDataWritingAtomic error:error] || ![fm removeItemAtPath:target error:error]) return nil;
    } else if ([op isEqual:@"toggle"]) {
        NSString *next=[base isEqual:n]?[n stringByAppendingString:@".disabled"]:base;
        if (![fm moveItemAtPath:target toPath:[dir stringByAppendingPathComponent:next] error:error]) return nil;
    } else if ([op isEqual:@"install"]) {
        NSURL *url=[NSURL URLWithString:m[@"url"]];
        if (![url.scheme isEqual:@"https"]||![url.host isEqual:@"cdn.modrinth.com"]||url.user||url.port||![n isEqual:base]||[fm fileExistsAtPath:target]) return nil;
        dispatch_semaphore_t done=dispatch_semaphore_create(0);
        __block NSError *failure=nil; __block BOOL saved=NO;
        NSURLSessionDownloadTask *task=[NSURLSession.sharedSession downloadTaskWithURL:url completionHandler:^(NSURL *tmp, NSURLResponse *response, NSError *err){
            failure=err;
            if(tmp && [(NSHTTPURLResponse *)response statusCode]==200 && [response.URL.host isEqual:@"cdn.modrinth.com"]){
                NSData *data=[NSData dataWithContentsOfURL:tmp options:NSDataReadingMappedIfSafe error:&failure];
                if(data && data.length<=UINT32_MAX){
                    unsigned char digest[CC_SHA512_DIGEST_LENGTH]; CC_SHA512(data.bytes,(CC_LONG)data.length,digest);
                    NSMutableString *hash=[NSMutableString string];for(int i=0;i<sizeof digest;i++)[hash appendFormat:@"%02x",digest[i]];
                    if([hash isEqual:m[@"hash"]])saved=[fm moveItemAtPath:tmp.path toPath:target error:&failure];
                }
            }
            dispatch_semaphore_signal(done);
        }];
        [task resume];dispatch_semaphore_wait(done,DISPATCH_TIME_FOREVER);
        if(!saved){*error=failure;return nil;}
        [fm removeItemAtPath:marker error:nil];
    } else return nil;
    return @YES;
}
- (void)userContentController:(WKUserContentController *)controller didReceiveScriptMessage:(WKScriptMessage *)message {
    if (!message.frameInfo.mainFrame || ![message.body isKindOfClass:NSDictionary.class]) return;
    NSDictionary *m=message.body;
    if ([m[@"action"] isEqual:@"import"]) {
        if (![@[@"mods",@"resourcepacks"] containsObject:m[@"folder"]]) return;
        self.importFolder=m[@"folder"]; self.importRequest=m[@"id"];
        UIDocumentPickerViewController *picker=[[UIDocumentPickerViewController alloc] initWithDocumentTypes:@[@"public.data"] inMode:UIDocumentPickerModeImport];
        picker.delegate=self; picker.allowsMultipleSelection=YES;
        [self presentViewController:picker animated:YES completion:nil];return;
    }
    dispatch_async(self.work,^{
        NSError *error=nil;id value=[self performRequest:m error:&error];
        NSArray *args=@[m[@"id"],@(value!=nil),value?:error.localizedDescription?:@"Could not complete this file operation."];
        NSData *json=[NSJSONSerialization dataWithJSONObject:args options:0 error:nil];
        NSString *s=[[NSString alloc] initWithData:json encoding:NSUTF8StringEncoding];
        dispatch_async(dispatch_get_main_queue(),^{[self.web evaluateJavaScript:[NSString stringWithFormat:@"window.vesperReply.apply(null,%@)",s] completionHandler:nil];});
    });
}
- (void)finishImport:(NSString *)message {
    NSArray *args=@[self.importRequest,@(message==nil),message?:@""];
    NSData *data=[NSJSONSerialization dataWithJSONObject:args options:0 error:nil];
    NSString *json=[[NSString alloc] initWithData:data encoding:NSUTF8StringEncoding];
    dispatch_async(dispatch_get_main_queue(),^{[self.web evaluateJavaScript:[NSString stringWithFormat:@"window.vesperReply.apply(null,%@)",json] completionHandler:nil];});
}
- (void)documentPickerWasCancelled:(UIDocumentPickerViewController *)controller {[self finishImport:nil];}
- (void)documentPicker:(UIDocumentPickerViewController *)controller didPickDocumentsAtURLs:(NSArray<NSURL *> *)urls {
    dispatch_async(self.work,^{
        NSFileManager *files=NSFileManager.defaultManager; NSError *error=nil;
        NSString *base=self.root.stringByResolvingSymlinksInPath.stringByStandardizingPath;
        NSString *dir=[base stringByAppendingPathComponent:self.importFolder];
        if (![dir.stringByResolvingSymlinksInPath isEqual:dir] || ![files createDirectoryAtPath:dir withIntermediateDirectories:YES attributes:nil error:&error]) {[self finishImport:@"Could not open the profile folder."]; return;}
        NSString *ext=[self.importFolder isEqual:@"mods"]?@"jar":@"zip";
        for(NSURL *url in urls) {
            NSString *n=url.lastPathComponent;
            if([n hasPrefix:@"."] || ![n.pathExtension isEqual:ext]) {[self finishImport:[NSString stringWithFormat:@"Choose a .%@ file.",ext]];return;}
            NSString *dest=[dir stringByAppendingPathComponent:n];
            if([files fileExistsAtPath:dest] || [files fileExistsAtPath:[dest stringByAppendingString:@".disabled"]]) {[self finishImport:[n stringByAppendingString:@" is already installed."]];return;}
            NSData *data=[NSData dataWithContentsOfURL:url options:NSDataReadingMappedIfSafe error:&error];
            if(data.length<4 || memcmp(data.bytes,"PK\003\004",4)!=0){[self finishImport:@"Choose a valid JAR or ZIP archive."];return;}
            if(![data writeToFile:dest options:NSDataWritingAtomic error:&error]){[self finishImport:error.localizedDescription];return;}
            [files removeItemAtPath:[dest stringByAppendingString:@".removed"] error:nil];
        }
        [self finishImport:nil];
    });
}
@end

#endif
