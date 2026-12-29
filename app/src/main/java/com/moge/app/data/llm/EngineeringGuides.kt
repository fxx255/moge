package com.moge.app.data.llm

// Reused by the compatibility prompt. Tool-capable models receive just the requested family.
internal const val POLE_ZERO_GUIDE = """零极点图用 poleZero，domain 为 "s" 或 "z"，zeros/poles 各用 [实部,虚部] 列表，重根重复写，总数 1~64。z 域自动画单位圆；可选 roc 的 min/max 是 Re(s) 或 |z| 的开区间边界，半平面/圆内外仅写一个边界，不得包含极点。未要求或不能确定 ROC 就省略，不要猜测。x/y 可给 min,max 限定视窗。
{"title":"离散系统零极点","poleZero":{"domain":"z","zeros":[[-1,0],[1,0]],"poles":[[0.4,0.3],[0.4,-0.3]],"roc":{"min":0.5}}}"""

internal const val BODE_GUIDE = """波特图用 bode，一张图含对数频率、幅值 dB 与相位 °。频率须为正，unit="rad/s" 或 "Hz"；外层 x.min/max 为频率范围，y.min/max 只限定幅值。解析模式：gainDb 为常数 20log10|K|，inverting=true 表示负增益，originOrder 为原点零点数减极点数（-8~8，参考频率 1），zeros/poles 列出实一阶因子 (1+j f/fc) 的正转折频率 fc，重复写表示重根，共≤12。自动计算曲线、转折、渐近斜率。例如 H(s)=10/(1+s/10)：
{"title":"一阶低通","x":{"min":0.1,"max":1000},"bode":{"unit":"rad/s","gainDb":20,"poles":[10]}}
任意系统或实测数据可改用 samples，按频率严格递增给出 2~512 组 [频率,dB,连续相位角度]，充分采样以免失真。可附区间内递增的转折频率 breaks 和各段 slopes（dB/dec，长度比 breaks 多 1），不得与解析模式混用。
{"bode":{"samples":[[1,-0.043,-5.71],[10,-3.01,-45],[100,-20.043,-84.29]],"breaks":[10],"slopes":[0,-20]}}"""

internal const val TIMING_GUIDE = """数字时序图用 timing，step 是每一格时长，unit 为单位。signals 提供 1~10 路信号，name 唯一。每路给 levels 字符串（0/1/X/Z，每字符一格）或总线 values 字符串数组（每项一格，相同的连续值会合并）；各路等长 2~32 格。可选 markers 最多 8 个不同时刻，index 是从 0 起算的格边界，时刻=index×step；可指定 signal 在明确的 01 或 10 跳变沿加箭头。
{"title":"上升沿采样","timing":{"step":5,"unit":"ns","signals":[{"name":"CLK","levels":"01010101"},{"name":"EN","levels":"00111100"},{"name":"D","values":["X","X","0x2A","0x2A","0x2A","0x13","0x13","Z"]}],"markers":[{"index":3,"label":"t₁","signal":"CLK"}]}}"""
