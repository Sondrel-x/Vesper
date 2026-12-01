#import <WebKit/WebKit.h>
#import "VesperProfileSeed.h"
#import <CommonCrypto/CommonDigest.h>

@interface VesperContent : UIViewController<WKScriptMessageHandler, WKNavigationDelegate>
@property(nonatomic,copy) NSString *root, *profileName, *game;
@property(nonatomic,strong) WKWebView *web;
@property(nonatomic,strong) dispatch_queue_t work;
@end

@implementation VesperContent
- (void)viewDidLoad {
    [super viewDidLoad];
    self.title=@"Profile content";
    self.work=dispatch_queue_create("dev.sondrel.vesper.profile", DISPATCH_QUEUE_SERIAL);
    WKWebViewConfiguration *configuration=[WKWebViewConfiguration new];
    [configuration.userContentController addScriptMessageHandler:self name:@"vesper"];
    self.web=[[WKWebView alloc] initWithFrame:CGRectZero configuration:configuration];
    self.web.navigationDelegate=self;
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
    if ([op isEqual:@"profile"] && !VesperSeed(self.root,error)) return nil;
    if ([op isEqual:@"profile"]) return @{@"name":self.profileName,@"game":self.game};
    if (![@[@"mods",@"resourcepacks"] containsObject:folder]) return nil;
    NSString *root=self.root.stringByResolvingSymlinksInPath.stringByStandardizingPath;
    NSString *dir=[root stringByAppendingPathComponent:folder];
    if (![dir.stringByResolvingSymlinksInPath isEqual:dir] || ![fm createDirectoryAtPath:dir withIntermediateDirectories:YES attributes:nil error:error]) return nil;
    NSString *ext=[folder isEqual:@"mods"]?@".jar":@".zip";
    NSString *off=[ext stringByAppendingString:@".disabled"];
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
    if ([op isEqual:@"remove"]) {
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
    dispatch_async(self.work,^{
        NSError *error=nil;id value=[self performRequest:m error:&error];
        NSArray *args=@[m[@"id"],@(value!=nil),value?:error.localizedDescription?:@"Could not complete this file operation."];
        NSData *json=[NSJSONSerialization dataWithJSONObject:args options:0 error:nil];
        NSString *s=[[NSString alloc] initWithData:json encoding:NSUTF8StringEncoding];
        dispatch_async(dispatch_get_main_queue(),^{[self.web evaluateJavaScript:[NSString stringWithFormat:@"window.vesperReply.apply(null,%@)",s] completionHandler:nil];});
    });
}
@end
