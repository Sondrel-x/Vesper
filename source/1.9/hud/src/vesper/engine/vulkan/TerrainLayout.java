package vesper.engine.vulkan;

import static vesper.engine.vulkan.TerrainStructs.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Re-derives every struct offset TerrainScene uses by walking the C member lists (Vulkan 1.0 headers, 64-bit natural
 * alignment) and compares with the TerrainStructs constants. Constants only: neither TerrainScene nor LWJGL is loaded.
 */
public final class TerrainLayout{
    private TerrainLayout(){}

    /** C struct walker: u32()/u64()/ptr() return the member offset; size() pads to the largest member alignment. */
    private static final class S{
        private int off, align=4;
        int u32(){int o=pad(off,4);off=o+4;return o;}
        int u64(){align=8;int o=pad(off,8);off=o+8;return o;}
        int ptr(){return u64();}
        int skip(int n32){int o=pad(off,4);off=o+4*n32;return o;}
        int size(){return pad(off,align);}
        static S head(){S s=new S();s.u32();s.ptr();return s;}   // sType, pNext
    }
    private static int pad(int v,int a){return (v+a-1)/a*a;}

    public static String problem(){
        List<String> bad=new ArrayList<>();
        S s;

        eq(bad,"features size",FEATURES_SIZE,55*4);
        // robustBufferAccess, fullDrawIndexUint32, imageCubeArray, independentBlend, geometryShader, tessellationShader,
        // sampleRateShading, dualSrcBlend, logicOp, multiDrawIndirect, drawIndirectFirstInstance
        eq(bad,"features multiDrawIndirect",FEATURE_MULTI_DRAW_INDIRECT,9*4);
        eq(bad,"features drawIndirectFirstInstance",FEATURE_DRAW_INDIRECT_FIRST_INSTANCE,10*4);
        // depthClamp, depthBiasClamp, fillModeNonSolid, depthBounds, wideLines, largePoints, alphaToOne, multiViewport, samplerAnisotropy
        eq(bad,"features samplerAnisotropy",FEATURE_SAMPLER_ANISOTROPY,(10+9)*4);

        s=new S(); int mpCount=s.u32(), mpTypes=s.skip(32*2); s.u32(); s.u64(); for(int i=1;i<32;i++)s.u64();
        eq(bad,"memprops type count",MEMPROPS_TYPE_COUNT,mpCount); eq(bad,"memprops types",MEMPROPS_TYPES,mpTypes);
        eq(bad,"memprops size",MEMPROPS_SIZE,s.size()); eq(bad,"memory type size",MEMTYPE_SIZE,8); eq(bad,"memory type flags",MEMTYPE_FLAGS,0);

        s=new S(); s.u32(); int fpOptimal=s.u32(); s.u32();
        eq(bad,"format props optimal",FORMAT_PROPS_OPTIMAL,fpOptimal); eq(bad,"format props size",FORMAT_PROPS_SIZE,s.size());

        s=new S(); int mrBytes=s.u64(), mrAlign=s.u64(), mrBits=s.u32();
        eq(bad,"memreq bytes",MEMREQ_BYTES,mrBytes); eq(bad,"memreq alignment",MEMREQ_ALIGNMENT,mrAlign);
        eq(bad,"memreq type bits",MEMREQ_TYPE_BITS,mrBits); eq(bad,"memreq size",MEMREQ_SIZE,s.size());

        s=S.head(); int maBytes=s.u64(), maType=s.u32();
        eq(bad,"mai bytes",MAI_BYTES,maBytes); eq(bad,"mai type",MAI_TYPE,maType); eq(bad,"mai size",MAI_SIZE,s.size());

        s=S.head(); int bcFlags=s.u32(), bcBytes=s.u64(), bcUsage=s.u32(), bcSharing=s.u32(); s.u32(); s.ptr();
        eq(bad,"bci flags",BCI_FLAGS,bcFlags); eq(bad,"bci bytes",BCI_BYTES,bcBytes); eq(bad,"bci usage",BCI_USAGE,bcUsage);
        eq(bad,"bci sharing",BCI_SHARING,bcSharing); eq(bad,"bci size",BCI_SIZE,s.size());

        s=S.head(); s.u32(); int imType=s.u32(), imFormat=s.u32(), imW=s.u32(), imH=s.u32(), imD=s.u32(), imMips=s.u32(),
                imLayers=s.u32(), imSamples=s.u32(), imTiling=s.u32(), imUsage=s.u32(), imSharing=s.u32(); s.u32(); s.ptr();
        int imInitial=s.u32();
        eq(bad,"imci type",IMCI_TYPE,imType); eq(bad,"imci format",IMCI_FORMAT,imFormat); eq(bad,"imci w",IMCI_W,imW);
        eq(bad,"imci h",IMCI_H,imH); eq(bad,"imci d",IMCI_D,imD); eq(bad,"imci mips",IMCI_MIPS,imMips);
        eq(bad,"imci layers",IMCI_LAYERS,imLayers); eq(bad,"imci samples",IMCI_SAMPLES,imSamples);
        eq(bad,"imci tiling",IMCI_TILING,imTiling); eq(bad,"imci usage",IMCI_USAGE,imUsage);
        eq(bad,"imci sharing",IMCI_SHARING,imSharing); eq(bad,"imci initial",IMCI_INITIAL,imInitial); eq(bad,"imci size",IMCI_SIZE,s.size());

        s=S.head(); s.u32(); int smCodeSize=s.u64(), smCode=s.ptr();
        eq(bad,"smci code size",SMCI_CODE_SIZE,smCodeSize); eq(bad,"smci code",SMCI_CODE,smCode); eq(bad,"smci size",SMCI_SIZE,s.size());

        s=S.head(); s.u32(); int psStage=s.u32(), psModule=s.u64(), psName=s.ptr(); s.ptr();
        eq(bad,"pss stage",PSS_STAGE,psStage); eq(bad,"pss module",PSS_MODULE,psModule); eq(bad,"pss name",PSS_NAME,psName);
        eq(bad,"pss size",PSS_SIZE,s.size());

        s=new S(); int vbBinding=s.u32(), vbStride=s.u32(), vbRate=s.u32();
        eq(bad,"vib binding",VIB_BINDING,vbBinding); eq(bad,"vib stride",VIB_STRIDE,vbStride); eq(bad,"vib rate",VIB_RATE,vbRate);
        eq(bad,"vib size",VIB_SIZE,s.size());
        s=new S(); int vaLocation=s.u32(), vaBinding=s.u32(), vaFormat=s.u32(), vaOffset=s.u32();
        eq(bad,"via location",VIA_LOCATION,vaLocation); eq(bad,"via binding",VIA_BINDING,vaBinding);
        eq(bad,"via format",VIA_FORMAT,vaFormat); eq(bad,"via offset",VIA_OFFSET,vaOffset); eq(bad,"via size",VIA_SIZE,s.size());

        s=S.head(); s.u32(); int viBindCount=s.u32(), viBinds=s.ptr(), viAttrCount=s.u32(), viAttrs=s.ptr();
        eq(bad,"pvi binding count",PVI_BINDING_COUNT,viBindCount); eq(bad,"pvi bindings",PVI_BINDINGS,viBinds);
        eq(bad,"pvi attribute count",PVI_ATTRIBUTE_COUNT,viAttrCount); eq(bad,"pvi attributes",PVI_ATTRIBUTES,viAttrs);
        eq(bad,"pvi size",PVI_SIZE,s.size());

        s=S.head(); s.u32(); int iaTopology=s.u32(); s.u32();
        eq(bad,"pia topology",PIA_TOPOLOGY,iaTopology); eq(bad,"pia size",PIA_SIZE,s.size());

        s=S.head(); s.u32(); int vpCount=s.u32(); s.ptr(); int vpScissors=s.u32(); s.ptr();
        eq(bad,"pvs viewport count",PVS_VIEWPORT_COUNT,vpCount); eq(bad,"pvs scissor count",PVS_SCISSOR_COUNT,vpScissors);
        eq(bad,"pvs size",PVS_SIZE,s.size());

        s=S.head(); s.u32(); s.u32(); s.u32(); int rsPolygon=s.u32(), rsCull=s.u32(), rsFront=s.u32(); s.u32(); s.u32(); s.u32(); s.u32();
        int rsLine=s.u32();
        eq(bad,"prs polygon",PRS_POLYGON,rsPolygon); eq(bad,"prs cull",PRS_CULL,rsCull); eq(bad,"prs front",PRS_FRONT,rsFront);
        eq(bad,"prs line width",PRS_LINE_WIDTH,rsLine); eq(bad,"prs size",PRS_SIZE,s.size());

        s=S.head(); s.u32(); int msSamples=s.u32(); s.u32(); s.u32(); s.ptr(); s.u32(); s.u32();
        eq(bad,"pms samples",PMS_SAMPLES,msSamples); eq(bad,"pms size",PMS_SIZE,s.size());

        s=S.head(); s.u32(); int dsTest=s.u32(), dsWrite=s.u32(), dsCompare=s.u32(); s.u32(); s.u32(); s.skip(7); s.skip(7); s.u32();
        int dsMax=s.u32();
        eq(bad,"pds test",PDS_TEST,dsTest); eq(bad,"pds write",PDS_WRITE,dsWrite); eq(bad,"pds compare",PDS_COMPARE,dsCompare);
        eq(bad,"pds max bounds",PDS_MAX_BOUNDS,dsMax); eq(bad,"pds size",PDS_SIZE,s.size());

        s=new S(); int baEnable=s.u32(), baSrcC=s.u32(), baDstC=s.u32(), baOpC=s.u32(), baSrcA=s.u32(), baDstA=s.u32(), baOpA=s.u32(), baMask=s.u32();
        eq(bad,"pcba enable",PCBA_ENABLE,baEnable); eq(bad,"pcba src color",PCBA_SRC_COLOR,baSrcC); eq(bad,"pcba dst color",PCBA_DST_COLOR,baDstC);
        eq(bad,"pcba color op",PCBA_COLOR_OP,baOpC); eq(bad,"pcba src alpha",PCBA_SRC_ALPHA,baSrcA); eq(bad,"pcba dst alpha",PCBA_DST_ALPHA,baDstA);
        eq(bad,"pcba alpha op",PCBA_ALPHA_OP,baOpA); eq(bad,"pcba write mask",PCBA_WRITE_MASK,baMask); eq(bad,"pcba size",PCBA_SIZE,s.size());

        s=S.head(); s.u32(); s.u32(); s.u32(); int cbCount=s.u32(), cbAtts=s.ptr(); s.skip(4);
        eq(bad,"pcb attachment count",PCB_ATTACHMENT_COUNT,cbCount); eq(bad,"pcb attachments",PCB_ATTACHMENTS,cbAtts);
        eq(bad,"pcb size",PCB_SIZE,s.size());

        s=S.head(); s.u32(); int dyCount=s.u32(), dyStates=s.ptr();
        eq(bad,"pdy count",PDY_COUNT,dyCount); eq(bad,"pdy states",PDY_STATES,dyStates); eq(bad,"pdy size",PDY_SIZE,s.size());

        s=S.head(); s.u32(); int gpStageCount=s.u32(), gpStages=s.ptr(), gpVertex=s.ptr(), gpAssembly=s.ptr(); s.ptr();
        int gpViewport=s.ptr(), gpRaster=s.ptr(), gpMultisample=s.ptr(), gpDepth=s.ptr(), gpBlend=s.ptr(), gpDynamic=s.ptr(),
                gpLayout=s.u64(), gpPass=s.u64(), gpSubpass=s.u32(); s.u64(); int gpBaseIndex=s.u32();
        eq(bad,"gpci stage count",GPCI_STAGE_COUNT,gpStageCount); eq(bad,"gpci stages",GPCI_STAGES,gpStages);
        eq(bad,"gpci vertex input",GPCI_VERTEX_INPUT,gpVertex); eq(bad,"gpci input assembly",GPCI_INPUT_ASSEMBLY,gpAssembly);
        eq(bad,"gpci viewport",GPCI_VIEWPORT,gpViewport); eq(bad,"gpci rasterization",GPCI_RASTERIZATION,gpRaster);
        eq(bad,"gpci multisample",GPCI_MULTISAMPLE,gpMultisample); eq(bad,"gpci depth stencil",GPCI_DEPTH_STENCIL,gpDepth);
        eq(bad,"gpci color blend",GPCI_COLOR_BLEND,gpBlend); eq(bad,"gpci dynamic",GPCI_DYNAMIC,gpDynamic);
        eq(bad,"gpci layout",GPCI_LAYOUT,gpLayout); eq(bad,"gpci render pass",GPCI_RENDER_PASS,gpPass);
        eq(bad,"gpci subpass",GPCI_SUBPASS,gpSubpass); eq(bad,"gpci base index",GPCI_BASE_INDEX,gpBaseIndex);
        eq(bad,"gpci size",GPCI_SIZE,s.size());

        s=new S(); int prStages=s.u32(), prOffset=s.u32(), prBytes=s.u32();
        eq(bad,"pcr stages",PCR_STAGES,prStages); eq(bad,"pcr offset",PCR_OFFSET,prOffset); eq(bad,"pcr bytes",PCR_BYTES,prBytes);
        eq(bad,"pcr size",PCR_SIZE,s.size());

        s=S.head(); s.u32(); int plSetCount=s.u32(), plSets=s.ptr(), plRangeCount=s.u32(), plRanges=s.ptr();
        eq(bad,"plci set count",PLCI_SET_COUNT,plSetCount); eq(bad,"plci sets",PLCI_SETS,plSets);
        eq(bad,"plci range count",PLCI_RANGE_COUNT,plRangeCount); eq(bad,"plci ranges",PLCI_RANGES,plRanges);
        eq(bad,"plci size",PLCI_SIZE,s.size());

        s=new S(); int lbBinding=s.u32(), lbType=s.u32(), lbCount=s.u32(), lbStages=s.u32(); s.ptr();
        eq(bad,"dslb binding",DSLB_BINDING,lbBinding); eq(bad,"dslb type",DSLB_TYPE,lbType); eq(bad,"dslb count",DSLB_COUNT,lbCount);
        eq(bad,"dslb stages",DSLB_STAGES,lbStages); eq(bad,"dslb size",DSLB_SIZE,s.size());
        s=S.head(); s.u32(); int dlCount=s.u32(), dlBindings=s.ptr();
        eq(bad,"dslci count",DSLCI_COUNT,dlCount); eq(bad,"dslci bindings",DSLCI_BINDINGS,dlBindings); eq(bad,"dslci size",DSLCI_SIZE,s.size());

        s=new S(); int psType=s.u32(), psCount=s.u32();
        eq(bad,"dps type",DPS_TYPE,psType); eq(bad,"dps count",DPS_COUNT,psCount); eq(bad,"dps size",DPS_SIZE,s.size());
        s=S.head(); s.u32(); int dpMax=s.u32(), dpCount=s.u32(), dpSizes=s.ptr();
        eq(bad,"dpci max sets",DPCI_MAX_SETS,dpMax); eq(bad,"dpci size count",DPCI_SIZE_COUNT,dpCount);
        eq(bad,"dpci sizes",DPCI_SIZES,dpSizes); eq(bad,"dpci size",DPCI_SIZE,s.size());
        s=S.head(); int daPool=s.u64(), daCount=s.u32(), daLayouts=s.ptr();
        eq(bad,"dsai pool",DSAI_POOL,daPool); eq(bad,"dsai count",DSAI_COUNT,daCount); eq(bad,"dsai layouts",DSAI_LAYOUTS,daLayouts);
        eq(bad,"dsai size",DSAI_SIZE,s.size());

        s=new S(); int diSampler=s.u64(), diView=s.u64(), diLayout=s.u32();
        eq(bad,"dii sampler",DII_SAMPLER,diSampler); eq(bad,"dii view",DII_VIEW,diView); eq(bad,"dii layout",DII_LAYOUT,diLayout);
        eq(bad,"dii size",DII_SIZE,s.size());
        s=S.head(); int wdSet=s.u64(), wdBinding=s.u32(), wdArray=s.u32(), wdCount=s.u32(), wdType=s.u32(), wdImage=s.ptr(); s.ptr(); s.ptr();
        eq(bad,"wds set",WDS_SET,wdSet); eq(bad,"wds binding",WDS_BINDING,wdBinding); eq(bad,"wds array",WDS_ARRAY,wdArray);
        eq(bad,"wds count",WDS_COUNT,wdCount); eq(bad,"wds type",WDS_TYPE,wdType); eq(bad,"wds image",WDS_IMAGE,wdImage);
        eq(bad,"wds size",WDS_SIZE,s.size());

        s=S.head(); s.u32(); int saMag=s.u32(), saMin=s.u32(), saMip=s.u32(), saU=s.u32(), saV=s.u32(), saW=s.u32(); s.u32();
        int saAnisotropy=s.u32(), saMaxAnisotropy=s.u32();
        eq(bad,"sampler anisotropy",SCI2_ANISOTROPY,saAnisotropy); eq(bad,"sampler max anisotropy",SCI2_MAX_ANISOTROPY,saMaxAnisotropy);
        s.u32(); s.u32(); int saMinLod=s.u32(), saMaxLod=s.u32(); s.u32(); s.u32();
        eq(bad,"sampler mag",SCI2_MAG,saMag); eq(bad,"sampler min",SCI2_MIN,saMin); eq(bad,"sampler mipmap",SCI2_MIPMAP,saMip);
        eq(bad,"sampler u",SCI2_U,saU); eq(bad,"sampler v",SCI2_V,saV); eq(bad,"sampler w",SCI2_W,saW);
        eq(bad,"sampler min lod",SCI2_MIN_LOD,saMinLod); eq(bad,"sampler max lod",SCI2_MAX_LOD,saMaxLod); eq(bad,"sampler size",SCI2_SIZE,s.size());

        s=new S(); int bOffset=s.u64(), bRow=s.u32(), bHeight=s.u32(), bAspect=s.u32(), bMip=s.u32(), bLayer=s.u32(), bLayers=s.u32(),
                bX=s.u32(), bY=s.u32(); s.u32(); eq(bad,"bic y",BIC_Y,bY); int bW=s.u32(), bH=s.u32(), bD=s.u32();
        eq(bad,"bic offset",BIC_OFFSET,bOffset); eq(bad,"bic row",BIC_ROW,bRow); eq(bad,"bic height",BIC_HEIGHT,bHeight);
        eq(bad,"bic aspect",BIC_ASPECT,bAspect); eq(bad,"bic mip",BIC_MIP,bMip); eq(bad,"bic layer",BIC_LAYER,bLayer);
        eq(bad,"bic layers",BIC_LAYERS,bLayers); eq(bad,"bic x",BIC_X,bX); eq(bad,"bic w",BIC_W,bW); eq(bad,"bic h",BIC_H,bH);
        eq(bad,"bic d",BIC_D,bD); eq(bad,"bic size",BIC_SIZE,s.size());

        s=S.head(); int mbSrc=s.u32(), mbDst=s.u32(), mbOld=s.u32(), mbNew=s.u32(), mbSrcQf=s.u32(), mbDstQf=s.u32(), mbImage=s.u64(),
                mbAspect=s.u32(), mbBaseMip=s.u32(), mbLevels=s.u32(), mbBaseLayer=s.u32(), mbLayers=s.u32();
        eq(bad,"imb src access",IMB_SRC_ACCESS,mbSrc); eq(bad,"imb dst access",IMB_DST_ACCESS,mbDst); eq(bad,"imb old",IMB_OLD,mbOld);
        eq(bad,"imb new",IMB_NEW,mbNew); eq(bad,"imb src qf",IMB_SRC_QF,mbSrcQf); eq(bad,"imb dst qf",IMB_DST_QF,mbDstQf);
        eq(bad,"imb image",IMB_IMAGE,mbImage); eq(bad,"imb aspect",IMB_ASPECT,mbAspect); eq(bad,"imb base mip",IMB_BASE_MIP,mbBaseMip);
        eq(bad,"imb levels",IMB_LEVELS,mbLevels); eq(bad,"imb base layer",IMB_BASE_LAYER,mbBaseLayer); eq(bad,"imb layers",IMB_LAYERS,mbLayers);
        eq(bad,"imb size",IMB_SIZE,s.size());

        s=new S(); for(int i=0;i<6;i++)s.u32();
        eq(bad,"viewport size",VIEWPORT_SIZE,s.size());
        s=new S(); for(int i=0;i<4;i++)s.u32();
        eq(bad,"rect size",RECT_SIZE,s.size());
        s=new S(); for(int i=0;i<5;i++)s.u32();
        eq(bad,"draw command size",COMMAND_BYTES,s.size());
        return bad.isEmpty()?null:String.join(", ",bad);
    }
    public static boolean ok(){return problem()==null;}

    private static void eq(List<String> bad,String what,int actual,int derived){
        if(actual!=derived)bad.add(what+"="+actual+" (C layout "+derived+")");
    }
}
