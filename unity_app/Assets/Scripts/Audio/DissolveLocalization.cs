using DissolveCrux.Gastric3D;

namespace DissolveCrux.Audio
{
    /// <summary>
    /// Crisp bilingual (Chinese / English) label table for the entire DissolveCrux Unity 6 app.
    /// </summary>
    public static class DissolveLocalization
    {
        public static string StationName(GastricStation s, bool zh) => s switch
        {
            GastricStation.Cardia => zh ? "贲门" : "Cardia",
            GastricStation.Fundus => zh ? "胃底" : "Fundus",
            GastricStation.Body => zh ? "胃体" : "Body",
            GastricStation.Angulus => zh ? "胃角" : "Angulus",
            GastricStation.Antrum => zh ? "胃窦" : "Antrum",
            GastricStation.Pylorus => zh ? "幽门" : "Pylorus",
            GastricStation.Duodenum => zh ? "十二指肠" : "Duodenum",
            _ => "",
        };

        public static string StationModeBadge(GastricStation s, bool zh) => s switch
        {
            GastricStation.Cardia => zh ? "顺镜·齿状线" : "Forward · Z-Line",
            GastricStation.Fundus => zh ? "倒镜反转·穹隆" : "Retroflex · Dome",
            GastricStation.Body => zh ? "顺镜·胃体" : "Forward · Body",
            GastricStation.Angulus => zh ? "倒镜反转·胃角切迹" : "Retroflex · Angulus",
            GastricStation.Antrum => zh ? "顺镜·胃窦" : "Forward · Antrum",
            GastricStation.Pylorus => zh ? "顺镜·幽门环" : "Forward · Pylorus",
            GastricStation.Duodenum => zh ? "顺镜·环状皱襞" : "Forward · Kerckring",
            _ => "",
        };

        public static string BodyZoneLabel(GastricBodyZone z, bool zh) => z switch
        {
            GastricBodyZone.Upper => zh ? "上部" : "Upper",
            GastricBodyZone.Mid => zh ? "中部" : "Mid",
            GastricBodyZone.Lower => zh ? "下部" : "Lower",
            _ => "",
        };

        public static string BodyWallLabel(GastricBodyWall w, bool zh) => w switch
        {
            GastricBodyWall.Panoramic => zh ? "全景" : "Pano",
            GastricBodyWall.Greater => zh ? "大弯" : "Greater",
            GastricBodyWall.Lesser => zh ? "小弯" : "Lesser",
            GastricBodyWall.Anterior => zh ? "前壁" : "Ant",
            GastricBodyWall.Posterior => zh ? "后壁" : "Post",
            _ => "",
        };

        public static string DigestionPhaseLabel(GastricDigestionPhase p, bool zh) => p switch
        {
            GastricDigestionPhase.FastingRest => zh ? "空腹静息" : "Fasting Rest",
            GastricDigestionPhase.ReceptiveRelaxation => zh ? "容受舒张" : "Receptive Relax",
            GastricDigestionPhase.ActiveGrinding => zh ? "蠕动研磨" : "Active Grinding",
            GastricDigestionPhase.AntralPropulsion => zh ? "胃窦推进" : "Antral Propulsion",
            GastricDigestionPhase.Emptying => zh ? "幽门排空" : "Pyloric Emptying",
            _ => "",
        };

        public static string IngestActionLabel(GastricIngestAction a, bool zh) => a switch
        {
            GastricIngestAction.DrinkWater => zh ? "喝水" : "Water",
            GastricIngestAction.DrinkCola => zh ? "喝可乐" : "Cola",
            GastricIngestAction.EatRice => zh ? "吃米饭" : "Rice",
            GastricIngestAction.EatFood => zh ? "吃食物" : "Meal",
            GastricIngestAction.SecreteAcid => zh ? "分泌胃液" : "Secrete Acid",
            GastricIngestAction.PromoteEmptying => zh ? "幽门排空" : "Empty Pylorus",
            GastricIngestAction.ResetFasting => zh ? "恢复空腹" : "Reset Fasting",
            _ => "",
        };
    }
}
