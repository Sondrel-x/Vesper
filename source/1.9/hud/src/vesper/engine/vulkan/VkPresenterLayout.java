package vesper.engine.vulkan;

import static vesper.engine.vulkan.VkStructs.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Re-derives every struct offset VkPresenter uses by walking the C member list with natural alignment (64-bit: 8-byte
 * pointers/handles, 4-byte uint32/enum/VkBool32/float), and compares with the hand-written VkStructs constants. Only
 * compile-time constants are read, so neither VkPresenter nor LWJGL is loaded.
 */
public final class VkPresenterLayout{
    private VkPresenterLayout(){}

    /** C struct walker: u32() / ptr() return the member offset; size() pads to the largest member alignment. */
    private static final class S{
        private int off, align=4;
        int u32(){int o=pad(off,4);off=o+4;return o;}
        int ptr(){align=8;int o=pad(off,8);off=o+8;return o;}
        int bytes(int n){int o=off;off+=n;return o;}
        int size(){return pad(off,align);}
        static S head(){S s=new S();s.u32();s.ptr();return s;}   // sType, pNext
    }
    private static int pad(int v,int a){return (v+a-1)/a*a;}

    public static String problem(){
        List<String> bad=new ArrayList<>();
        S s;

        s=S.head(); s.u32(); int iciApp=s.ptr(), iciLayerCount=s.u32(), iciLayers=s.ptr(), iciExtCount=s.u32(), iciExts=s.ptr();
        eq(bad,"ici app",ICI_APP,iciApp); eq(bad,"ici layer count",ICI_LAYER_COUNT,iciLayerCount); eq(bad,"ici layers",ICI_LAYERS,iciLayers);
        eq(bad,"ici ext count",ICI_EXT_COUNT,iciExtCount); eq(bad,"ici exts",ICI_EXTS,iciExts); eq(bad,"ici size",ICI_SIZE,s.size());
        eq(bad,"ici flags",ICI_FLAGS,16);

        s=new S(); s.bytes(NAME_MAX); s.u32(); s.u32(); s.bytes(NAME_MAX);
        eq(bad,"layer size",LAYER_SIZE,s.size());
        eq(bad,"extension size",EXT_SIZE,NAME_MAX+4);
        eq(bad,"props name",P_NAME,5*4);
        eq(bad,"props type",P_TYPE,4*4);

        s=new S(); int qfFlags=s.u32(), qfCount=s.u32(); s.u32(); s.u32(); s.u32(); s.u32();
        eq(bad,"queue family flags",QF_FLAGS,qfFlags); eq(bad,"queue family count",QF_COUNT,qfCount); eq(bad,"queue family size",QF_SIZE,s.size());

        s=S.head(); s.u32(); int dqFamily=s.u32(), dqCount=s.u32(), dqPrio=s.ptr();
        eq(bad,"dqci family",DQCI_FAMILY,dqFamily); eq(bad,"dqci count",DQCI_COUNT,dqCount); eq(bad,"dqci priorities",DQCI_PRIORITIES,dqPrio);
        eq(bad,"dqci size",DQCI_SIZE,s.size());

        s=S.head(); s.u32(); int dQueueCount=s.u32(), dQueues=s.ptr(), dLayerCount=s.u32(), dLayers=s.ptr(), dExtCount=s.u32(),
                dExts=s.ptr(), dFeatures=s.ptr();
        eq(bad,"dci queue count",DCI_QUEUE_COUNT,dQueueCount); eq(bad,"dci queues",DCI_QUEUES,dQueues);
        eq(bad,"dci layer count",DCI_LAYER_COUNT,dLayerCount); eq(bad,"dci layers",DCI_LAYERS,dLayers);
        eq(bad,"dci ext count",DCI_EXT_COUNT,dExtCount); eq(bad,"dci exts",DCI_EXTS,dExts); eq(bad,"dci features",DCI_FEATURES,dFeatures);
        eq(bad,"dci size",DCI_SIZE,s.size());

        s=new S(); int cMin=s.u32(), cMax=s.u32(), cCurW=s.u32(), cCurH=s.u32(), cMinW=s.u32(), cMinH=s.u32(), cMaxW=s.u32(),
                cMaxH=s.u32(); s.u32(); int cTransforms=s.u32(), cCurTransform=s.u32(), cComposite=s.u32(), cUsage=s.u32();
        eq(bad,"caps min images",CAPS_MIN_IMAGES,cMin); eq(bad,"caps max images",CAPS_MAX_IMAGES,cMax);
        eq(bad,"caps current w",CAPS_CUR_W,cCurW); eq(bad,"caps current h",CAPS_CUR_H,cCurH);
        eq(bad,"caps min w",CAPS_MIN_W,cMinW); eq(bad,"caps min h",CAPS_MIN_H,cMinH);
        eq(bad,"caps max w",CAPS_MAX_W,cMaxW); eq(bad,"caps max h",CAPS_MAX_H,cMaxH);
        eq(bad,"caps transforms",CAPS_TRANSFORMS,cTransforms); eq(bad,"caps current transform",CAPS_CUR_TRANSFORM,cCurTransform);
        eq(bad,"caps composite",CAPS_COMPOSITE,cComposite); eq(bad,"caps usage",CAPS_USAGE,cUsage); eq(bad,"caps size",CAPS_SIZE,s.size());

        s=new S(); int sfFormat=s.u32(), sfSpace=s.u32();
        eq(bad,"surface format",SF_FORMAT,sfFormat); eq(bad,"surface color space",SF_COLOR_SPACE,sfSpace); eq(bad,"surface format size",SF_SIZE,s.size());

        s=S.head(); s.u32(); int scSurface=s.ptr(), scMin=s.u32(), scFormat=s.u32(), scSpace=s.u32(), scW=s.u32(), scH=s.u32(),
                scLayers=s.u32(), scUsage=s.u32(), scSharing=s.u32(), scQfCount=s.u32(), scQf=s.ptr(), scTransform=s.u32(),
                scComposite=s.u32(), scMode=s.u32(), scClipped=s.u32(), scOld=s.ptr();
        eq(bad,"sci surface",SCI_SURFACE,scSurface); eq(bad,"sci min images",SCI_MIN_IMAGES,scMin); eq(bad,"sci format",SCI_FORMAT,scFormat);
        eq(bad,"sci color space",SCI_COLOR_SPACE,scSpace); eq(bad,"sci w",SCI_W,scW); eq(bad,"sci h",SCI_H,scH);
        eq(bad,"sci layers",SCI_LAYERS,scLayers); eq(bad,"sci usage",SCI_USAGE,scUsage); eq(bad,"sci sharing",SCI_SHARING,scSharing);
        eq(bad,"sci qf count",SCI_QF_COUNT,scQfCount); eq(bad,"sci qf",SCI_QF,scQf); eq(bad,"sci transform",SCI_TRANSFORM,scTransform);
        eq(bad,"sci composite",SCI_COMPOSITE,scComposite); eq(bad,"sci present mode",SCI_PRESENT_MODE,scMode);
        eq(bad,"sci clipped",SCI_CLIPPED,scClipped); eq(bad,"sci old",SCI_OLD,scOld); eq(bad,"sci size",SCI_SIZE,s.size());

        s=S.head(); s.u32(); int ivImage=s.ptr(), ivType=s.u32(), ivFormat=s.u32(), ivComponents=s.u32(); s.u32(); s.u32(); s.u32();
        int ivAspect=s.u32(), ivBaseMip=s.u32(), ivLevels=s.u32(), ivBaseLayer=s.u32(), ivLayers=s.u32();
        eq(bad,"ivci image",IVCI_IMAGE,ivImage); eq(bad,"ivci type",IVCI_TYPE,ivType); eq(bad,"ivci format",IVCI_FORMAT,ivFormat);
        eq(bad,"ivci components",IVCI_COMPONENTS,ivComponents); eq(bad,"ivci aspect",IVCI_ASPECT,ivAspect);
        eq(bad,"ivci base mip",IVCI_BASE_MIP,ivBaseMip); eq(bad,"ivci levels",IVCI_LEVELS,ivLevels);
        eq(bad,"ivci base layer",IVCI_BASE_LAYER,ivBaseLayer); eq(bad,"ivci layer count",IVCI_LAYER_COUNT,ivLayers);
        eq(bad,"ivci size",IVCI_SIZE,s.size());

        s=new S(); s.u32(); int adFormat=s.u32(), adSamples=s.u32(), adLoad=s.u32(), adStore=s.u32(), adStencilLoad=s.u32(),
                adStencilStore=s.u32(), adInitial=s.u32(), adFinal=s.u32();
        eq(bad,"ad format",AD_FORMAT,adFormat); eq(bad,"ad samples",AD_SAMPLES,adSamples); eq(bad,"ad load",AD_LOAD,adLoad);
        eq(bad,"ad store",AD_STORE,adStore); eq(bad,"ad stencil load",AD_STENCIL_LOAD,adStencilLoad);
        eq(bad,"ad stencil store",AD_STENCIL_STORE,adStencilStore); eq(bad,"ad initial",AD_INITIAL,adInitial);
        eq(bad,"ad final",AD_FINAL,adFinal); eq(bad,"ad size",AD_SIZE,s.size());

        s=new S(); int arAttachment=s.u32(), arLayout=s.u32();
        eq(bad,"ar attachment",AR_ATTACHMENT,arAttachment); eq(bad,"ar layout",AR_LAYOUT,arLayout); eq(bad,"ar size",AR_SIZE,s.size());

        s=new S(); s.u32(); int sdBind=s.u32(), sdInputCount=s.u32(), sdInputs=s.ptr(), sdColorCount=s.u32(), sdColors=s.ptr(),
                sdResolve=s.ptr(), sdDepth=s.ptr(), sdPreserveCount=s.u32(), sdPreserve=s.ptr();
        eq(bad,"sd bind point",SD_BIND_POINT,sdBind); eq(bad,"sd input count",SD_INPUT_COUNT,sdInputCount); eq(bad,"sd inputs",SD_INPUTS,sdInputs);
        eq(bad,"sd color count",SD_COLOR_COUNT,sdColorCount); eq(bad,"sd colors",SD_COLORS,sdColors); eq(bad,"sd resolve",SD_RESOLVE,sdResolve);
        eq(bad,"sd depth",SD_DEPTH,sdDepth); eq(bad,"sd preserve count",SD_PRESERVE_COUNT,sdPreserveCount);
        eq(bad,"sd preserve",SD_PRESERVE,sdPreserve); eq(bad,"sd size",SD_SIZE,s.size());

        s=new S(); int dSrc=s.u32(), dDst=s.u32(), dSrcStage=s.u32(), dDstStage=s.u32(), dSrcAccess=s.u32(), dDstAccess=s.u32(), dFlags=s.u32();
        eq(bad,"dep src",DEP_SRC,dSrc); eq(bad,"dep dst",DEP_DST,dDst); eq(bad,"dep src stage",DEP_SRC_STAGE,dSrcStage);
        eq(bad,"dep dst stage",DEP_DST_STAGE,dDstStage); eq(bad,"dep src access",DEP_SRC_ACCESS,dSrcAccess);
        eq(bad,"dep dst access",DEP_DST_ACCESS,dDstAccess); eq(bad,"dep flags",DEP_FLAGS,dFlags); eq(bad,"dep size",DEP_SIZE,s.size());

        s=S.head(); s.u32(); int rpAttCount=s.u32(), rpAtts=s.ptr(), rpSubCount=s.u32(), rpSubs=s.ptr(), rpDepCount=s.u32(), rpDeps=s.ptr();
        eq(bad,"rpci attachment count",RPCI_ATTACHMENT_COUNT,rpAttCount); eq(bad,"rpci attachments",RPCI_ATTACHMENTS,rpAtts);
        eq(bad,"rpci subpass count",RPCI_SUBPASS_COUNT,rpSubCount); eq(bad,"rpci subpasses",RPCI_SUBPASSES,rpSubs);
        eq(bad,"rpci dependency count",RPCI_DEP_COUNT,rpDepCount); eq(bad,"rpci dependencies",RPCI_DEPS,rpDeps);
        eq(bad,"rpci size",RPCI_SIZE,s.size());

        s=S.head(); s.u32(); int fbPass=s.ptr(), fbAttCount=s.u32(), fbAtts=s.ptr(), fbW=s.u32(), fbH=s.u32(), fbLayers=s.u32();
        eq(bad,"fbci render pass",FBCI_RENDER_PASS,fbPass); eq(bad,"fbci attachment count",FBCI_ATTACHMENT_COUNT,fbAttCount);
        eq(bad,"fbci attachments",FBCI_ATTACHMENTS,fbAtts); eq(bad,"fbci w",FBCI_W,fbW); eq(bad,"fbci h",FBCI_H,fbH);
        eq(bad,"fbci layers",FBCI_LAYERS,fbLayers); eq(bad,"fbci size",FBCI_SIZE,s.size());

        s=S.head(); int cpFlags=s.u32(), cpFamily=s.u32();
        eq(bad,"cpci flags",CPCI_FLAGS,cpFlags); eq(bad,"cpci family",CPCI_FAMILY,cpFamily); eq(bad,"cpci size",CPCI_SIZE,s.size());

        s=S.head(); int caPool=s.ptr(), caLevel=s.u32(), caCount=s.u32();
        eq(bad,"cbai pool",CBAI_POOL,caPool); eq(bad,"cbai level",CBAI_LEVEL,caLevel); eq(bad,"cbai count",CBAI_COUNT,caCount);
        eq(bad,"cbai size",CBAI_SIZE,s.size());

        s=S.head(); int cbFlags=s.u32(), cbInheritance=s.ptr();
        eq(bad,"cbbi flags",CBBI_FLAGS,cbFlags); eq(bad,"cbbi inheritance",CBBI_INHERITANCE,cbInheritance); eq(bad,"cbbi size",CBBI_SIZE,s.size());

        s=S.head(); int rbPass=s.ptr(), rbFb=s.ptr(), rbX=s.u32(), rbY=s.u32(), rbW=s.u32(), rbH=s.u32(), rbClearCount=s.u32(), rbClears=s.ptr();
        eq(bad,"rpbi render pass",RPBI_RENDER_PASS,rbPass); eq(bad,"rpbi framebuffer",RPBI_FRAMEBUFFER,rbFb);
        eq(bad,"rpbi x",RPBI_X,rbX); eq(bad,"rpbi y",RPBI_Y,rbY); eq(bad,"rpbi w",RPBI_W,rbW); eq(bad,"rpbi h",RPBI_H,rbH);
        eq(bad,"rpbi clear count",RPBI_CLEAR_COUNT,rbClearCount); eq(bad,"rpbi clears",RPBI_CLEARS,rbClears); eq(bad,"rpbi size",RPBI_SIZE,s.size());
        eq(bad,"clear value size",CLEAR_SIZE,4*4);

        s=S.head(); int syncFlags=s.u32();
        eq(bad,"sync flags",SYNC_CI_FLAGS,syncFlags); eq(bad,"sync size",SYNC_CI_SIZE,s.size());

        s=S.head(); int suWaitCount=s.u32(), suWaits=s.ptr(), suStages=s.ptr(), suCbCount=s.u32(), suCbs=s.ptr(), suSignalCount=s.u32(), suSignals=s.ptr();
        eq(bad,"submit wait count",SUBMIT_WAIT_COUNT,suWaitCount); eq(bad,"submit waits",SUBMIT_WAITS,suWaits);
        eq(bad,"submit wait stages",SUBMIT_WAIT_STAGES,suStages); eq(bad,"submit cb count",SUBMIT_CB_COUNT,suCbCount);
        eq(bad,"submit cbs",SUBMIT_CBS,suCbs); eq(bad,"submit signal count",SUBMIT_SIGNAL_COUNT,suSignalCount);
        eq(bad,"submit signals",SUBMIT_SIGNALS,suSignals); eq(bad,"submit size",SUBMIT_SIZE,s.size());

        s=S.head(); int prWaitCount=s.u32(), prWaits=s.ptr(), prScCount=s.u32(), prScs=s.ptr(), prIndices=s.ptr(), prResults=s.ptr();
        eq(bad,"present wait count",PRESENT_WAIT_COUNT,prWaitCount); eq(bad,"present waits",PRESENT_WAITS,prWaits);
        eq(bad,"present swapchain count",PRESENT_SWAPCHAIN_COUNT,prScCount); eq(bad,"present swapchains",PRESENT_SWAPCHAINS,prScs);
        eq(bad,"present indices",PRESENT_INDICES,prIndices); eq(bad,"present results",PRESENT_RESULTS,prResults);
        eq(bad,"present size",PRESENT_SIZE,s.size());

        s=S.head(); s.ptr(); s.u32(); s.ptr(); s.u32(); int appApi=s.u32();
        eq(bad,"app api",APP_API,appApi); eq(bad,"app size",APP_SIZE,s.size());
        return bad.isEmpty()?null:String.join(", ",bad);
    }
    public static boolean ok(){return problem()==null;}

    private static void eq(List<String> bad,String what,int actual,int derived){
        if(actual!=derived)bad.add(what+"="+actual+" (C layout "+derived+")");
    }
}
