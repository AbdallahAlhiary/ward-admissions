package AbCode;

public abstract class ReportTemplate {
	protected String title;
	protected String summary;
	protected String content;
	protected Date reportDate;
	protected String adminName;
	
	public ReportTemplate(String title, String summary, String content, Date reportDate, String adminName) {
		this.title = title;
		this.summary = summary;
		this.content = content;
		this.reportDate = reportDate;
		this.adminName = adminName;
	}
	
	public final String Generate_Report() {
		return Get_Title() +
				Get_Summary() +
				Get_Content() +
				Get_Footer();
	}
	
	protected abstract String Get_Title();
	
	protected abstract String Get_Summary();
	
	protected abstract String Get_Content();
	
	protected abstract String Get_Footer();
}