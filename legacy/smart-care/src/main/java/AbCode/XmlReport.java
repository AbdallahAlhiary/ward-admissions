package AbCode;

public class XmlReport extends ReportTemplate {
	
	public XmlReport(String title, String summary, String content, Date reportDate, String adminName) {
		super(title, summary, content, reportDate, adminName);
	}
	
	@Override
	protected String Get_Title() {
		return "<report>\n<title>" + title + "</title>\n";
	}
	
	@Override
	protected String Get_Summary() {
		return "<summary>" + summary + "</summary>\n";
	}
	
	@Override
	protected String Get_Content() {
		return "<content>\n" + content + "\n</content>\n";
	}
	
	@Override
	protected String Get_Footer() {
		return "<date>" + reportDate.Get_Date() + "</date>\n" +
				"<admin>" + adminName + "</admin>\n" +
				"</report>";
	}
}